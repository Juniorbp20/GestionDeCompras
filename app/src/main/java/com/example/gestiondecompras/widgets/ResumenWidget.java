package com.example.gestiondecompras.widgets;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.widget.RemoteViews;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.WorkerThread;
import androidx.core.content.ContextCompat;

import com.example.gestiondecompras.R;
import com.example.gestiondecompras.activities.MainActivity;
import com.example.gestiondecompras.database.AppDatabase;
import com.example.gestiondecompras.models.Tarjeta;
import com.example.gestiondecompras.utils.DetallePedido;
import com.example.gestiondecompras.utils.Dinero;
import com.example.gestiondecompras.utils.RecordatorioUtils;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

/**
 * Widget de la pantalla de inicio: lo pendiente por cobrar, los pedidos atrasados y el
 * próximo pago de tarjeta. Se actualiza cada 30 minutos y cada vez que se usa la app.
 */
public class ResumenWidget extends AppWidgetProvider {

    /** Próximo pago de tarjeta con deuda. */
    static final class ProximoPago {
        final Tarjeta tarjeta;
        final Calendar fecha;
        final int dias;

        ProximoPago(Tarjeta tarjeta, Calendar fecha, int dias) {
            this.tarjeta = tarjeta;
            this.fecha = fecha;
            this.dias = dias;
        }
    }

    /** Pide a todos los widgets colocados que se actualicen (no hace nada si no hay ninguno). */
    public static void actualizar(@NonNull Context context) {
        Context app = context.getApplicationContext();
        AppWidgetManager manager = AppWidgetManager.getInstance(app);
        if (manager == null) return;
        int[] ids = manager.getAppWidgetIds(new ComponentName(app, ResumenWidget.class));
        if (ids == null || ids.length == 0) return;
        Intent intent = new Intent(app, ResumenWidget.class);
        intent.setAction(AppWidgetManager.ACTION_APPWIDGET_UPDATE);
        intent.putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids);
        app.sendBroadcast(intent);
    }

    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        // Las consultas no pueden ir en el hilo principal: se hacen en segundo plano
        PendingResult pendiente = goAsync();
        Context app = context.getApplicationContext();
        new Thread(() -> {
            try {
                RemoteViews vistas = construir(app);
                for (int id : ids) {
                    manager.updateAppWidget(id, vistas);
                }
            } catch (RuntimeException e) {
                // Si la base de datos no está disponible se mantiene la última vista
            } finally {
                pendiente.finish();
            }
        }, "ResumenWidget").start();
    }

    @WorkerThread
    private static RemoteViews construir(Context context) {
        AppDatabase db = AppDatabase.getInstance(context);
        double porCobrar = db.pedidoDao().totalPorCobrarGlobal();
        int pedidosPorCobrar = db.pedidoDao().countPorCobrar();
        Calendar hoy = Calendar.getInstance();
        int atrasados = db.pedidoDao().countAtrasados(inicioDelDia(hoy));
        ProximoPago pago = proximoPago(db.tarjetaDao().getAllTarjetas(), hoy);

        RemoteViews v = new RemoteViews(context.getPackageName(), R.layout.widget_resumen);
        v.setTextViewText(R.id.widget_por_cobrar, DetallePedido.moneda(Math.max(0, porCobrar)));
        v.setTextViewText(R.id.widget_pedidos, context.getResources().getQuantityString(
                R.plurals.widget_pedidos_por_cobrar, pedidosPorCobrar, pedidosPorCobrar));
        v.setTextViewText(R.id.widget_atrasados, String.valueOf(atrasados));
        v.setTextColor(R.id.widget_atrasados, ContextCompat.getColor(context,
                atrasados > 0 ? R.color.error_color : R.color.gray_dark));
        v.setTextViewText(R.id.widget_proximo_pago, textoPago(context, pago));

        Intent abrir = new Intent(context, MainActivity.class);
        abrir.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        v.setOnClickPendingIntent(R.id.widget_raiz, PendingIntent.getActivity(context, 0, abrir,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        return v;
    }

    /** La tarjeta con deuda cuya fecha de pago llega antes (null si ninguna tiene día de pago y deuda). */
    @Nullable
    static ProximoPago proximoPago(@Nullable List<Tarjeta> tarjetas, @NonNull Calendar hoy) {
        if (tarjetas == null) return null;
        ProximoPago mejor = null;
        for (Tarjeta t : tarjetas) {
            if (t.getDiaPago() <= 0 || !Dinero.esPositivo(t.getDeudaActual())) continue;
            Calendar fecha = RecordatorioUtils.proximaFechaDelMes(t.getDiaPago(), hoy);
            int dias = RecordatorioUtils.diasEntre(hoy, fecha);
            if (mejor == null || dias < mejor.dias) {
                mejor = new ProximoPago(t, fecha, dias);
            }
        }
        return mejor;
    }

    private static String textoPago(Context context, @Nullable ProximoPago pago) {
        if (pago == null) return context.getString(R.string.widget_sin_pagos);
        String nombre = pago.tarjeta.getAlias() != null && !pago.tarjeta.getAlias().trim().isEmpty()
                ? pago.tarjeta.getAlias().trim() : context.getString(R.string.tarjeta);
        String cuando;
        if (pago.dias == 0) {
            cuando = context.getString(R.string.widget_hoy);
        } else if (pago.dias == 1) {
            cuando = context.getString(R.string.widget_manana);
        } else {
            cuando = new SimpleDateFormat("d MMM", Locale.getDefault()).format(pago.fecha.getTime());
        }
        return context.getString(R.string.widget_pago_formato, nombre, cuando);
    }

    private static long inicioDelDia(Calendar fecha) {
        Calendar inicio = (Calendar) fecha.clone();
        inicio.set(Calendar.HOUR_OF_DAY, 0);
        inicio.set(Calendar.MINUTE, 0);
        inicio.set(Calendar.SECOND, 0);
        inicio.set(Calendar.MILLISECOND, 0);
        return inicio.getTimeInMillis();
    }
}

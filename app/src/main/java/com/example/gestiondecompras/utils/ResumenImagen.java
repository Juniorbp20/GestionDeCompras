package com.example.gestiondecompras.utils;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.example.gestiondecompras.R;
import com.example.gestiondecompras.database.AppDatabase;
import com.example.gestiondecompras.models.Abono;
import com.example.gestiondecompras.models.Pedido;

import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Genera el resumen del pedido como imagen (PNG, estilo comprobante) para enviarlo al cliente.
 * Incluye lo que debe y sus abonos; nunca el costo ni la ganancia del negocio.
 */
public final class ResumenImagen extends ComprobanteImagen {

    private static final int MAX_ABONOS = 10;

    private final Pedido p;
    private final List<Abono> abonos;
    private final SimpleDateFormat sdf = new SimpleDateFormat("dd/MM/yyyy", Locale.getDefault());

    private ResumenImagen(Context context, Pedido pedido, List<Abono> abonos) {
        super(context);
        this.p = pedido;
        this.abonos = abonos;
    }

    /** Interfaz para recibir la imagen ya generada (en el hilo principal). */
    interface AlGenerar {
        void listo(@Nullable Uri uri);
    }

    /** Lee los abonos del pedido y genera la imagen en segundo plano. */
    static void generar(@NonNull Context context, @NonNull Pedido pedido, @NonNull AlGenerar callback) {
        Context app = context.getApplicationContext();
        Toast.makeText(context, R.string.resumen_imagen_generando, Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            Uri uri;
            try {
                AppDatabase db = AppDatabase.getInstance(app);
                List<Abono> abonos = db.abonoDao().getAbonosPorPedido(pedido.getId());
                pedido.totalAbonado = db.abonoDao().getTotalAbonado(pedido.getId());
                ResumenImagen r = new ResumenImagen(app, pedido, abonos);
                uri = guardar(app, r.generar(app.getString(R.string.resumen_imagen_titulo),
                                app.getString(R.string.resumen_imagen_fecha, r.sdf.format(new Date()))),
                        "resumen_pedido_" + pedido.getId());
            } catch (IOException | RuntimeException e) {
                uri = null;
            }
            Uri resultado = uri;
            new Handler(Looper.getMainLooper()).post(() -> callback.listo(resultado));
        }, "ResumenImagen").start();
    }

    /** Genera la imagen y abre el selector para compartirla (WhatsApp, correo…). */
    public static void compartir(@NonNull Context context, @NonNull Pedido pedido) {
        generar(context, pedido, uri -> abrirSelector(context, uri,
                context.getString(R.string.pedido_share_subject, pedido.getClienteNombre()),
                context.getString(R.string.pedido_enviar_resumen)));
    }

    /**
     * Recordatorio de cobro: genera la imagen del pedido y la envía, con el mensaje de recordatorio,
     * directamente al chat de WhatsApp del número indicado (ya normalizado y no vacío).
     */
    static void recordarCobro(@NonNull Context context, @NonNull Pedido pedido, @NonNull String numero) {
        generar(context, pedido, uri -> enviarPorWhatsApp(context, uri, numero,
                DetallePedido.mensajeRecordatorio(context, pedido),
                context.getString(R.string.pedido_share_subject, pedido.getClienteNombre()),
                context.getString(R.string.recordatorio_whatsapp)));
    }

    static String primerNombre(@Nullable String nombre) {
        if (nombre == null || nombre.trim().isEmpty()) return "";
        return nombre.trim().split("\\s+")[0];
    }

    // ===== Dibujo =====

    /** Dibuja los datos del pedido dentro de la tarjeta y devuelve dónde termina. */
    @Override
    float contenido() {
        y = ARRIBA_TARJETA + 40;
        etiqueta(context.getString(R.string.pedido_detalle_cliente));
        y += 58;
        escribir(recortar(p.getClienteNombre(), 52, negrita), MARGEN, y, 52, TEXTO, negrita);
        String tienda = DetallePedido.tiendaYArticulo(p);
        if (!tienda.isEmpty()) {
            y += 52;
            escribir(recortar(tienda, 34, regular), MARGEN, y, 34, GRIS, regular);
        }
        y += 10;
        separador();

        fila(context.getString(R.string.pedido_detalle_fecha_compra),
                p.getFechaRegistro() != null ? sdf.format(p.getFechaRegistro()) : context.getString(R.string.sin_dato), TEXTO);
        fila(context.getString(R.string.pedido_detalle_fecha_entrega),
                p.getFechaEntrega() != null ? sdf.format(p.getFechaEntrega()) : context.getString(R.string.sin_dato), TEXTO);
        if (p.getRastreo() != null && !p.getRastreo().trim().isEmpty()) {
            fila(context.getString(R.string.detalle_seguimiento), p.getRastreo().trim(), TEXTO);
        }
        filaEstado(p.getEstado());
        separador();

        fila(context.getString(R.string.resumen_total), DetallePedido.moneda(p.getTotalGeneral()), TEXTO);
        fila(context.getString(R.string.pedido_detalle_abonado), DetallePedido.moneda(p.getTotalAbonado()), VERDE);

        // Abonos (los más recientes primero)
        if (abonos != null && !abonos.isEmpty()) {
            y += 40;
            etiqueta(context.getString(R.string.resumen_imagen_abonos));
            int mostrados = 0;
            for (Abono a : abonos) {
                y += 46;
                if (mostrados++ >= MAX_ABONOS) {
                    escribir(context.getString(R.string.resumen_imagen_mas_abonos, abonos.size() - MAX_ABONOS),
                            MARGEN, y, 28, GRIS, regular);
                    break;
                }
                String metodo = a.metodo != null && !a.metodo.isEmpty() ? " · " + a.metodo : "";
                escribir(sdf.format(new Date(a.fechaEpoch)) + metodo, MARGEN, y, 30, GRIS, regular);
                escribirDerecha(DetallePedido.moneda(a.monto), ANCHO - MARGEN, y, 30, TEXTO, semibold);
            }
        }

        boolean saldado = !Dinero.esPositivo(p.getSaldo());
        return cajaSaldo(context.getString(saldado ? R.string.resumen_imagen_saldado : R.string.resumen_imagen_saldo),
                DetallePedido.moneda(p.getSaldo()), saldado);
    }

    private void filaEstado(String estado) {
        y += 60;
        escribir(context.getString(R.string.resumen_estado), MARGEN, y, 32, GRIS, regular);
        String valor = estado != null ? estado.toUpperCase(Locale.getDefault()) : "";
        estilo(24, Color.WHITE, semibold);
        float ancho = texto.measureText(valor) + 44;
        relleno.setColor(context.getColor(DetallePedido.colorEstado(estado)));
        float derecha = ANCHO - MARGEN;
        canvas.drawRoundRect(new RectF(derecha - ancho, y - 38, derecha, y + 12), 25, 25, relleno);
        texto.setTextAlign(Paint.Align.CENTER);
        canvas.drawText(valor, derecha - ancho / 2f, y - 4, texto);
        texto.setTextAlign(Paint.Align.LEFT);
    }
}

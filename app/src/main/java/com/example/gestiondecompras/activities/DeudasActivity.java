package com.example.gestiondecompras.activities;

import android.content.res.ColorStateList;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.example.gestiondecompras.R;
import com.example.gestiondecompras.database.AppDatabase;
import com.example.gestiondecompras.databinding.ActivityFinListaBinding;
import com.example.gestiondecompras.databinding.DialogFinDeudaBinding;
import com.example.gestiondecompras.models.finanzas.Deuda;
import com.example.gestiondecompras.utils.Dinero;
import com.example.gestiondecompras.utils.HojaAcciones;
import com.example.gestiondecompras.utils.finanzas.DialogoMonto;
import com.example.gestiondecompras.utils.finanzas.UiFinanzas;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Deudas y préstamos personales: lo que debo y lo que me deben, con lo pagado hasta ahora. */
public class DeudasActivity extends AppCompatActivity {

    private static final String ESTADO_TIPO = "tipo_deuda";

    private ActivityFinListaBinding binding;
    private AppDatabase db;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private String tipo = Deuda.TIPO_DEBO;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityFinListaBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        db = AppDatabase.getInstance(this);
        if (savedInstanceState != null) {
            tipo = savedInstanceState.getString(ESTADO_TIPO, Deuda.TIPO_DEBO);
        }

        binding.toolbar.setTitle(R.string.fin_deudas);
        binding.toolbar.setNavigationOnClickListener(v -> finish());
        binding.fabNuevo.setText(R.string.fin_nueva_deuda);
        binding.fabNuevo.setOnClickListener(v -> editar(null));

        binding.grupoTipo.setVisibility(View.VISIBLE);
        binding.chipGasto.setText(R.string.fin_deuda_debo);
        binding.chipIngreso.setText(R.string.fin_deuda_me_deben);
        (Deuda.TIPO_DEBO.equals(tipo) ? binding.chipGasto : binding.chipIngreso).setChecked(true);
        binding.grupoTipo.setOnCheckedStateChangeListener((g, ids) -> {
            tipo = ids.contains(R.id.chipIngreso) ? Deuda.TIPO_ME_DEBEN : Deuda.TIPO_DEBO;
            cargar();
        });
        cargar();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString(ESTADO_TIPO, tipo);
    }

    private void cargar() {
        final String tipoActual = tipo;
        executor.execute(() -> {
            List<Deuda> deudas = db.deudaDao().getPorTipo(tipoActual);
            double pendiente = db.deudaDao().totalPendiente(tipoActual);
            runOnUiThread(() -> {
                if (tipoActual.equals(tipo)) mostrar(deudas, pendiente);
            });
        });
    }

    private void mostrar(List<Deuda> deudas, double pendiente) {
        if (isFinishing()) return;
        boolean debo = Deuda.TIPO_DEBO.equals(tipo);
        binding.layoutLista.removeAllViews();
        boolean vacio = deudas.isEmpty();
        binding.cardLista.setVisibility(vacio ? View.GONE : View.VISIBLE);
        binding.tvVacio.setText(debo ? R.string.fin_deudas_vacio_debo : R.string.fin_deudas_vacio_me_deben);
        binding.tvVacio.setVisibility(vacio ? View.VISIBLE : View.GONE);
        binding.tvAyuda.setText(getString(debo ? R.string.fin_deudas_total_debo : R.string.fin_deudas_total_me_deben,
                UiFinanzas.moneda(pendiente)));
        binding.tvAyuda.setVisibility(vacio ? View.GONE : View.VISIBLE);

        int colorPendiente = ContextCompat.getColor(this, debo ? R.color.error_color : R.color.success_color);
        LayoutInflater inflater = LayoutInflater.from(this);
        for (Deuda d : deudas) {
            View fila = inflater.inflate(R.layout.item_fin_gestion, binding.layoutLista, false);
            ImageView icono = fila.findViewById(R.id.ivIcono);
            icono.setImageResource(debo ? R.drawable.ic_trending_down : R.drawable.ic_trending_up);
            icono.setBackgroundResource(R.drawable.bg_icon_tile);
            icono.setImageTintList(ColorStateList.valueOf(colorPendiente));
            ((TextView) fila.findViewById(R.id.tvTitulo)).setText(d.persona);

            StringBuilder detalle = new StringBuilder();
            if (!TextUtils.isEmpty(d.concepto)) detalle.append(d.concepto).append(" · ");
            detalle.append(UiFinanzas.fechaCorta(d.fechaEpoch)).append(" · ")
                    .append(getString(R.string.fin_deuda_pagado_de, UiFinanzas.moneda(d.pagado), UiFinanzas.moneda(d.monto)));
            TextView sub = fila.findViewById(R.id.tvSubtitulo);
            sub.setText(detalle);
            sub.setVisibility(View.VISIBLE);

            boolean saldada = d.estaSaldada();
            ProgressBar barra = fila.findViewById(R.id.pbProgreso);
            barra.setVisibility(View.VISIBLE);
            barra.setProgress(d.monto > 0 ? (int) Math.min(100, Math.round(d.pagado * 100.0 / d.monto)) : 0);
            barra.setProgressTintList(ColorStateList.valueOf(ContextCompat.getColor(this, R.color.success_color)));
            TextView valor = fila.findViewById(R.id.tvValor);
            if (saldada) {
                valor.setText(R.string.fin_deuda_saldada);
                valor.setTextColor(ContextCompat.getColor(this, R.color.gray));
                fila.setAlpha(0.6f);
            } else {
                valor.setText(UiFinanzas.moneda(d.getPendiente()));
                valor.setTextColor(colorPendiente);
            }
            fila.setOnClickListener(v -> {
                if (saldada) editar(d);
                else registrarPago(d);
            });
            fila.findViewById(R.id.btnMas).setOnClickListener(v -> acciones(d));
            binding.layoutLista.addView(fila);
        }
    }

    private void acciones(Deuda d) {
        HojaAcciones hoja = HojaAcciones.de(this, d.persona)
                .subtitulo(getString(R.string.fin_deuda_pendiente, UiFinanzas.moneda(d.getPendiente())));
        if (!d.estaSaldada()) {
            hoja.accion(R.drawable.ic_payments, R.string.fin_deuda_registrar_pago, () -> registrarPago(d));
        }
        hoja.accion(R.drawable.ic_edit, R.string.accion_editar, () -> editar(d))
                .peligrosa(R.drawable.ic_delete, R.string.accion_eliminar, () -> eliminar(d))
                .mostrar();
    }

    private void registrarPago(Deuda d) {
        double pendiente = d.getPendiente();
        DialogoMonto.mostrar(this, getString(d.esMia() ? R.string.fin_deuda_pago_a : R.string.fin_deuda_cobro_de, d.persona),
                getString(R.string.fin_deuda_pendiente, UiFinanzas.moneda(pendiente)), pendiente,
                R.string.fin_deuda_registrar_pago, monto -> executor.execute(() -> {
                    d.pagado = Dinero.sumar(d.pagado, monto);
                    db.deudaDao().update(d);
                    cargar();
                }));
    }

    private void eliminar(Deuda d) {
        new AlertDialog.Builder(this)
                .setTitle(R.string.fin_deuda_eliminar)
                .setMessage(getString(R.string.fin_deuda_eliminar_mensaje, d.persona))
                .setPositiveButton(R.string.accion_eliminar, (x, w) -> executor.execute(() -> {
                    db.deudaDao().eliminar(d.id);
                    cargar();
                }))
                .setNegativeButton(R.string.accion_cancelar, null)
                .show();
    }

    private void editar(@Nullable Deuda existente) {
        DialogFinDeudaBinding b = DialogFinDeudaBinding.inflate(getLayoutInflater());
        String tipoInicial = existente != null ? existente.tipo : tipo;
        (Deuda.TIPO_ME_DEBEN.equals(tipoInicial) ? b.chipMeDeben : b.chipDebo).setChecked(true);
        if (existente != null) {
            b.etPersona.setText(existente.persona);
            b.etConcepto.setText(existente.concepto);
            b.etMonto.setText(String.format(Locale.US, "%.2f", existente.monto));
            b.etPagado.setText(String.format(Locale.US, "%.2f", existente.pagado));
        }
        AlertDialog dialogo = new AlertDialog.Builder(this)
                .setTitle(existente != null ? R.string.fin_editar_deuda : R.string.fin_nueva_deuda)
                .setView(b.getRoot())
                .setPositiveButton(R.string.fin_guardar, null)
                .setNegativeButton(R.string.accion_cancelar, null)
                .create();
        dialogo.setOnShowListener(x -> dialogo.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String persona = String.valueOf(b.etPersona.getText()).trim();
            if (persona.isEmpty()) {
                b.tilPersona.setError(getString(R.string.fin_deuda_persona_requerida));
                return;
            }
            b.tilPersona.setError(null);
            double monto = DialogoMonto.leer(b.etMonto);
            if (!Dinero.esPositivo(monto)) {
                b.tilMonto.setError(getString(R.string.fin_monto_invalido));
                return;
            }
            b.tilMonto.setError(null);
            double pagado = Math.max(0, DialogoMonto.leer(b.etPagado));
            if (Dinero.mayorQue(pagado, monto)) {
                b.tilPagado.setError(getString(R.string.fin_monto_maximo, UiFinanzas.moneda(monto)));
                return;
            }
            String concepto = String.valueOf(b.etConcepto.getText()).trim();
            String tipoElegido = b.chipMeDeben.isChecked() ? Deuda.TIPO_ME_DEBEN : Deuda.TIPO_DEBO;
            executor.execute(() -> {
                Deuda d = existente != null ? existente : new Deuda();
                d.tipo = tipoElegido;
                d.persona = persona;
                d.concepto = concepto.isEmpty() ? null : concepto;
                d.monto = monto;
                d.pagado = pagado;
                if (existente == null) {
                    d.fechaEpoch = System.currentTimeMillis();
                    db.deudaDao().insert(d);
                } else {
                    db.deudaDao().update(d);
                }
                runOnUiThread(() -> {
                    // Muestra la lista del tipo guardado para que la deuda nueva quede a la vista
                    if (!tipoElegido.equals(tipo)) {
                        (Deuda.TIPO_DEBO.equals(tipoElegido) ? binding.chipGasto : binding.chipIngreso).setChecked(true);
                    } else {
                        cargar();
                    }
                });
            });
            dialogo.dismiss();
        }));
        dialogo.show();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        executor.shutdown();
    }
}

package com.example.gestiondecompras.activities;

import android.content.res.ColorStateList;
import android.os.Bundle;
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
import com.example.gestiondecompras.databinding.DialogFinMetaBinding;
import com.example.gestiondecompras.models.finanzas.Meta;
import com.example.gestiondecompras.utils.Dinero;
import com.example.gestiondecompras.utils.HojaAcciones;
import com.example.gestiondecompras.utils.finanzas.DialogoMonto;
import com.example.gestiondecompras.utils.finanzas.UiFinanzas;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Metas de ahorro: cuánto se quiere juntar para algo y cuánto se lleva apartado. */
public class MetasActivity extends AppCompatActivity {

    private ActivityFinListaBinding binding;
    private AppDatabase db;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityFinListaBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        db = AppDatabase.getInstance(this);

        binding.toolbar.setTitle(R.string.fin_metas);
        binding.toolbar.setNavigationOnClickListener(v -> finish());
        binding.fabNuevo.setText(R.string.fin_nueva_meta);
        binding.fabNuevo.setIconResource(R.drawable.ic_savings);
        binding.fabNuevo.setOnClickListener(v -> editar(null));
        binding.tvVacio.setText(R.string.fin_metas_vacio);
        cargar();
    }

    private void cargar() {
        executor.execute(() -> {
            List<Meta> metas = db.metaDao().getTodas();
            runOnUiThread(() -> mostrar(metas));
        });
    }

    private void mostrar(List<Meta> metas) {
        if (isFinishing()) return;
        binding.layoutLista.removeAllViews();
        boolean vacio = metas.isEmpty();
        binding.cardLista.setVisibility(vacio ? View.GONE : View.VISIBLE);
        binding.tvVacio.setVisibility(vacio ? View.VISIBLE : View.GONE);
        double ahorrado = 0;
        double objetivo = 0;
        LayoutInflater inflater = LayoutInflater.from(this);
        for (Meta m : metas) {
            ahorrado = Dinero.sumar(ahorrado, m.ahorrado);
            objetivo = Dinero.sumar(objetivo, m.objetivo);
            View fila = inflater.inflate(R.layout.item_fin_gestion, binding.layoutLista, false);
            ImageView icono = fila.findViewById(R.id.ivIcono);
            icono.setImageResource(R.drawable.ic_savings);
            icono.setBackgroundResource(R.drawable.bg_icon_tile);
            icono.setImageTintList(ColorStateList.valueOf(ContextCompat.getColor(this, R.color.accent_gold)));
            ((TextView) fila.findViewById(R.id.tvTitulo)).setText(m.nombre);

            double pct = m.objetivo > 0 ? m.ahorrado * 100.0 / m.objetivo : 0;
            boolean cumplida = m.estaCumplida();
            TextView sub = fila.findViewById(R.id.tvSubtitulo);
            sub.setText(getString(R.string.fin_meta_detalle, UiFinanzas.moneda(m.ahorrado),
                    UiFinanzas.moneda(m.objetivo), UiFinanzas.porcentaje(Math.min(100, pct))));
            sub.setVisibility(View.VISIBLE);
            ProgressBar barra = fila.findViewById(R.id.pbProgreso);
            barra.setVisibility(View.VISIBLE);
            barra.setProgress((int) Math.min(100, Math.round(pct)));
            barra.setProgressTintList(ColorStateList.valueOf(ContextCompat.getColor(this,
                    cumplida ? R.color.success_color : R.color.accent_gold)));
            TextView valor = fila.findViewById(R.id.tvValor);
            if (cumplida) {
                valor.setText(R.string.fin_meta_cumplida);
                valor.setTextColor(ContextCompat.getColor(this, R.color.success_color));
            } else {
                valor.setText(getString(R.string.fin_meta_faltan, UiFinanzas.moneda(m.getFaltante())));
            }
            fila.setOnClickListener(v -> aportar(m));
            fila.findViewById(R.id.btnMas).setOnClickListener(v -> acciones(m));
            binding.layoutLista.addView(fila);
        }
        if (vacio) {
            binding.tvAyuda.setVisibility(View.GONE);
        } else {
            binding.tvAyuda.setText(getString(R.string.fin_metas_resumen, UiFinanzas.moneda(ahorrado),
                    UiFinanzas.moneda(objetivo)));
            binding.tvAyuda.setVisibility(View.VISIBLE);
        }
    }

    private void acciones(Meta m) {
        HojaAcciones hoja = HojaAcciones.de(this, m.nombre)
                .accion(R.drawable.ic_add_circle, R.string.fin_meta_aportar, () -> aportar(m));
        if (Dinero.esPositivo(m.ahorrado)) {
            hoja.accion(R.drawable.ic_remove, R.string.fin_meta_retirar, () -> retirar(m));
        }
        hoja.accion(R.drawable.ic_edit, R.string.accion_editar, () -> editar(m))
                .peligrosa(R.drawable.ic_delete, R.string.accion_eliminar, () -> eliminar(m))
                .mostrar();
    }

    private void aportar(Meta m) {
        String info = m.estaCumplida() ? getString(R.string.fin_meta_ya_cumplida)
                : getString(R.string.fin_meta_faltan, UiFinanzas.moneda(m.getFaltante()));
        DialogoMonto.mostrar(this, getString(R.string.fin_meta_aportar_a, m.nombre), info, null,
                R.string.fin_meta_aportar, monto -> guardarAhorro(m, Dinero.sumar(m.ahorrado, monto)));
    }

    private void retirar(Meta m) {
        DialogoMonto.mostrar(this, getString(R.string.fin_meta_retirar_de, m.nombre),
                getString(R.string.fin_meta_ahorrado_actual, UiFinanzas.moneda(m.ahorrado)), m.ahorrado,
                R.string.fin_meta_retirar, monto -> guardarAhorro(m, Dinero.restar(m.ahorrado, monto)));
    }

    private void guardarAhorro(Meta m, double nuevoAhorro) {
        boolean antesCumplida = m.estaCumplida();
        m.ahorrado = nuevoAhorro;
        boolean ahoraCumplida = m.estaCumplida();
        executor.execute(() -> {
            db.metaDao().update(m);
            runOnUiThread(() -> {
                if (!antesCumplida && ahoraCumplida) {
                    new AlertDialog.Builder(this)
                            .setTitle(R.string.fin_meta_felicidades)
                            .setMessage(getString(R.string.fin_meta_felicidades_mensaje, m.nombre))
                            .setPositiveButton(R.string.novedades_entendido, null)
                            .show();
                }
            });
            cargar();
        });
    }

    private void eliminar(Meta m) {
        new AlertDialog.Builder(this)
                .setTitle(R.string.fin_meta_eliminar)
                .setMessage(getString(R.string.fin_meta_eliminar_mensaje, m.nombre))
                .setPositiveButton(R.string.accion_eliminar, (d, w) -> executor.execute(() -> {
                    db.metaDao().eliminar(m.id);
                    cargar();
                }))
                .setNegativeButton(R.string.accion_cancelar, null)
                .show();
    }

    private void editar(@Nullable Meta existente) {
        DialogFinMetaBinding d = DialogFinMetaBinding.inflate(getLayoutInflater());
        if (existente != null) {
            d.etNombre.setText(existente.nombre);
            d.etObjetivo.setText(String.format(Locale.US, "%.2f", existente.objetivo));
            d.etAhorrado.setText(String.format(Locale.US, "%.2f", existente.ahorrado));
        }
        AlertDialog dialogo = new AlertDialog.Builder(this)
                .setTitle(existente != null ? R.string.fin_editar_meta : R.string.fin_nueva_meta)
                .setView(d.getRoot())
                .setPositiveButton(R.string.fin_guardar, null)
                .setNegativeButton(R.string.accion_cancelar, null)
                .create();
        dialogo.setOnShowListener(x -> dialogo.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String nombre = String.valueOf(d.etNombre.getText()).trim();
            if (nombre.isEmpty()) {
                d.tilNombre.setError(getString(R.string.fin_nombre_requerido));
                return;
            }
            d.tilNombre.setError(null);
            double objetivo = DialogoMonto.leer(d.etObjetivo);
            if (!Dinero.esPositivo(objetivo)) {
                d.tilObjetivo.setError(getString(R.string.fin_monto_invalido));
                return;
            }
            double ahorrado = Math.max(0, DialogoMonto.leer(d.etAhorrado));
            executor.execute(() -> {
                Meta m = existente != null ? existente : new Meta();
                m.nombre = nombre;
                m.objetivo = objetivo;
                m.ahorrado = ahorrado;
                if (existente == null) {
                    m.fechaEpoch = System.currentTimeMillis();
                    db.metaDao().insert(m);
                } else {
                    db.metaDao().update(m);
                }
                cargar();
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

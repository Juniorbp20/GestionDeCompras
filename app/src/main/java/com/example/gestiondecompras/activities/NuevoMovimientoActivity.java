package com.example.gestiondecompras.activities;

import android.app.DatePickerDialog;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.PickVisualMediaRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.ColorUtils;

import com.example.gestiondecompras.R;
import com.example.gestiondecompras.database.AppDatabase;
import com.example.gestiondecompras.databinding.ActivityNuevoMovimientoBinding;
import com.example.gestiondecompras.models.finanzas.CategoriaFin;
import com.example.gestiondecompras.models.finanzas.Cuenta;
import com.example.gestiondecompras.models.finanzas.Movimiento;
import com.example.gestiondecompras.models.finanzas.Recurrente;
import com.example.gestiondecompras.servicios.FinanzasServicio;
import com.example.gestiondecompras.utils.Dinero;
import com.example.gestiondecompras.utils.HojaAcciones;
import com.example.gestiondecompras.utils.Recibos;
import com.example.gestiondecompras.utils.finanzas.CalculosFinancieros;
import com.example.gestiondecompras.utils.finanzas.UiFinanzas;
import com.example.gestiondecompras.utils.finanzas.VisualFinanzas;
import com.google.android.material.chip.Chip;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Alta, edición y duplicado de ingresos, gastos y transferencias entre cuentas. */
public class NuevoMovimientoActivity extends AppCompatActivity {

    public static final String EXTRA_ID = "extra_movimiento_id";
    public static final String EXTRA_DUPLICAR_ID = "extra_movimiento_duplicar_id";
    public static final String EXTRA_TIPO = "extra_movimiento_tipo";

    private ActivityNuevoMovimientoBinding binding;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private AppDatabase db;

    /** Movimiento en edición (null = nuevo). */
    @Nullable private Movimiento edicion;
    private String tipo = Movimiento.TIPO_GASTO;
    private long fecha = System.currentTimeMillis();
    @Nullable private Long categoriaSeleccionada;
    private List<Cuenta> cuentas = new ArrayList<>();
    private int cuentaSeleccionada = 0;
    /** Foto del comprobante (archivo en files/recibos) o null. */
    @Nullable private String foto;
    private boolean fotoRestaurada = false;
    private static final String ESTADO_FOTO = "foto_movimiento";

    private final ActivityResultLauncher<Uri> lanzadorCamara = registerForActivityResult(
            new ActivityResultContracts.TakePicture(), exito -> {
                if (Boolean.TRUE.equals(exito)) procesarFoto(Recibos.uriTemporalCamara(this), true);
                else Recibos.borrarTemporalCamara(this);
            });
    private final ActivityResultLauncher<PickVisualMediaRequest> lanzadorGaleria = registerForActivityResult(
            new ActivityResultContracts.PickVisualMedia(), uri -> {
                if (uri != null) procesarFoto(uri, false);
            });

    /** Cuenta de destino de una transferencia (índice en {@link #cuentas} + 1; 0 = ninguna). */
    private int cuentaDestinoSeleccionada = 0;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityNuevoMovimientoBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        db = AppDatabase.getInstance(this);

        binding.toolbar.setNavigationOnClickListener(v -> finish());
        String tipoExtra = getIntent().getStringExtra(EXTRA_TIPO);
        if (Movimiento.TIPO_INGRESO.equals(tipoExtra) || Movimiento.TIPO_TRANSFERENCIA.equals(tipoExtra)) {
            tipo = tipoExtra;
        }
        binding.grupoTipo.check(botonDeTipo(tipo));
        aplicarTipo();
        binding.grupoTipo.addOnButtonCheckedListener((grupo, id, marcado) -> {
            if (!marcado) return;
            String nuevo = id == R.id.btnTipoIngreso ? Movimiento.TIPO_INGRESO
                    : id == R.id.btnTipoTransferencia ? Movimiento.TIPO_TRANSFERENCIA : Movimiento.TIPO_GASTO;
            if (!nuevo.equals(tipo)) {
                tipo = nuevo;
                categoriaSeleccionada = null;
                aplicarTipo();
                if (!Movimiento.TIPO_TRANSFERENCIA.equals(tipo)) cargarCategorias();
            }
        });

        binding.etFecha.setText(UiFinanzas.fechaCorta(fecha));
        binding.etFecha.setOnClickListener(v -> elegirFecha());
        binding.swRepetir.setOnCheckedChangeListener((b, marcado) ->
                binding.grupoFrecuencia.setVisibility(marcado ? View.VISIBLE : View.GONE));
        binding.btnGestionarCategorias.setOnClickListener(v ->
                startActivity(new Intent(this, CategoriasFinActivity.class)));
        binding.spCuenta.setOnItemClickListener((p, v, pos, id) -> cuentaSeleccionada = pos);
        binding.spCuentaDestino.setOnItemClickListener((p, v, pos, id) -> cuentaDestinoSeleccionada = pos);
        binding.btnGuardar.setOnClickListener(v -> guardar());
        binding.btnAdjuntarFoto.setOnClickListener(v -> elegirOrigenFoto());
        binding.ivFoto.setOnClickListener(v -> Recibos.abrir(this, foto));
        binding.btnQuitarFoto.setOnClickListener(v -> {
            foto = null;
            mostrarFoto();
        });
        if (savedInstanceState != null) {
            foto = savedInstanceState.getString(ESTADO_FOTO);
            fotoRestaurada = true;
            mostrarFoto();
        }

        long idEdicion = getIntent().getLongExtra(EXTRA_ID, -1);
        long idDuplicar = getIntent().getLongExtra(EXTRA_DUPLICAR_ID, -1);
        if (idEdicion > 0 || idDuplicar > 0) {
            boolean esDuplicado = idEdicion <= 0;
            binding.toolbar.setTitle(esDuplicado ? R.string.fin_nuevo_movimiento : R.string.fin_editar_movimiento);
            // La repetición solo se configura al crear; un recurrente existente se gestiona en su pantalla
            if (!esDuplicado) binding.cardRepetir.setVisibility(View.GONE);
            executor.execute(() -> {
                Movimiento m = db.movimientoDao().getById(esDuplicado ? idDuplicar : idEdicion);
                runOnUiThread(() -> cargarMovimiento(m, esDuplicado));
            });
        } else {
            if (!Movimiento.TIPO_TRANSFERENCIA.equals(tipo)) cargarCategorias();
            cargarCuentas(null, null);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Al volver de "Gestionar categorías" se refrescan los chips
        if (binding.grupoCategorias.getChildCount() > 0 && !Movimiento.TIPO_TRANSFERENCIA.equals(tipo)) {
            cargarCategorias();
        }
    }

    private void cargarMovimiento(@Nullable Movimiento m, boolean esDuplicado) {
        if (m == null || isFinishing()) {
            cargarCategorias();
            cargarCuentas(null, null);
            return;
        }
        if (!esDuplicado) edicion = m;
        tipo = m.tipo;
        binding.grupoTipo.check(botonDeTipo(tipo));
        aplicarTipo();
        binding.etMonto.setText(String.format(java.util.Locale.US, "%.2f", m.monto));
        binding.etDescripcion.setText(m.descripcion);
        binding.etNotas.setText(m.notas);
        // La foto no se copia al duplicar; al girar la pantalla se conserva la elegida
        if (!esDuplicado && !fotoRestaurada) {
            foto = m.foto;
            mostrarFoto();
        }
        if (!esDuplicado) fecha = m.fechaEpoch;
        binding.etFecha.setText(UiFinanzas.fechaCorta(fecha));
        categoriaSeleccionada = m.categoriaId;
        if (!m.esTransferencia()) cargarCategorias();
        cargarCuentas(m.cuentaId, m.cuentaDestinoId);
        if (!esDuplicado && m.esDeAbono()) bloquearCamposDeAbono();
    }

    private static int botonDeTipo(String tipo) {
        if (Movimiento.TIPO_INGRESO.equals(tipo)) return R.id.btnTipoIngreso;
        if (Movimiento.TIPO_TRANSFERENCIA.equals(tipo)) return R.id.btnTipoTransferencia;
        return R.id.btnTipoGasto;
    }

    /** Muestra u oculta los campos según sea ingreso/gasto (categoría) o transferencia (dos cuentas). */
    private void aplicarTipo() {
        boolean transferencia = Movimiento.TIPO_TRANSFERENCIA.equals(tipo);
        binding.seccionCategoria.setVisibility(transferencia ? View.GONE : View.VISIBLE);
        binding.tilCuentaDestino.setVisibility(transferencia ? View.VISIBLE : View.GONE);
        binding.tilCuenta.setHint(transferencia ? R.string.fin_cuenta_origen : R.string.fin_cuenta);
        // Las transferencias no se repiten (y la descripción es opcional)
        if (transferencia) binding.swRepetir.setChecked(false);
        binding.cardRepetir.setVisibility(transferencia || edicion != null ? View.GONE : View.VISIBLE);
    }

    /**
     * Un ingreso generado por un abono solo admite cambiar cuenta, categoría, descripción y notas:
     * el monto, la fecha y el tipo vienen del abono del pedido.
     */
    private void bloquearCamposDeAbono() {
        binding.tvAvisoAbono.setVisibility(View.VISIBLE);
        binding.grupoTipo.setEnabled(false);
        for (int i = 0; i < binding.grupoTipo.getChildCount(); i++) {
            binding.grupoTipo.getChildAt(i).setEnabled(false);
        }
        binding.etMonto.setEnabled(false);
        binding.etFecha.setEnabled(false);
    }

    private void cargarCategorias() {
        final String tipoActual = tipo;
        executor.execute(() -> {
            List<CategoriaFin> lista = db.categoriaFinDao().getActivasPorTipo(tipoActual);
            // Si se edita un movimiento con una categoría archivada, se muestra igualmente
            if (categoriaSeleccionada != null) {
                boolean esta = false;
                for (CategoriaFin c : lista) if (c.id == categoriaSeleccionada) esta = true;
                if (!esta) {
                    CategoriaFin archivada = db.categoriaFinDao().getById(categoriaSeleccionada);
                    if (archivada != null && tipoActual.equals(archivada.tipo)) lista.add(archivada);
                }
            }
            runOnUiThread(() -> mostrarCategorias(lista));
        });
    }

    private void mostrarCategorias(List<CategoriaFin> lista) {
        if (isFinishing()) return;
        binding.grupoCategorias.removeAllViews();
        for (CategoriaFin c : lista) {
            Chip chip = new Chip(this, null, com.google.android.material.R.attr.chipStyle);
            chip.setText(c.nombre);
            chip.setCheckable(true);
            chip.setCheckedIconVisible(false);
            int color = ContextCompat.getColor(this, VisualFinanzas.color(c.colorKey));
            chip.setChipIconResource(VisualFinanzas.icono(c.iconoKey));
            chip.setChipIconTint(ColorStateList.valueOf(color));
            chip.setChipIconVisible(true);
            int[][] estados = {{android.R.attr.state_checked}, {}};
            chip.setChipBackgroundColor(new ColorStateList(estados, new int[]{
                    ColorUtils.setAlphaComponent(color, 60),
                    ContextCompat.getColor(this, R.color.background_card)}));
            chip.setChipStrokeColor(new ColorStateList(estados, new int[]{color,
                    ContextCompat.getColor(this, R.color.card_stroke)}));
            chip.setChipStrokeWidth(getResources().getDisplayMetrics().density);
            chip.setId(View.generateViewId());
            chip.setTag(c.id);
            chip.setChecked(categoriaSeleccionada != null && c.id == categoriaSeleccionada);
            chip.setOnCheckedChangeListener((b, marcado) -> {
                if (marcado) categoriaSeleccionada = c.id;
                else if (categoriaSeleccionada != null && categoriaSeleccionada == c.id) categoriaSeleccionada = null;
            });
            binding.grupoCategorias.addView(chip);
        }
    }

    private void cargarCuentas(@Nullable Long cuentaId, @Nullable Long cuentaDestinoId) {
        executor.execute(() -> {
            FinanzasServicio.asegurarCuentasBase(this, db);
            List<Cuenta> lista = db.cuentaDao().getActivas();
            // Si se edita un movimiento con una cuenta archivada, se muestra igualmente
            for (Long id : new Long[]{cuentaId, cuentaDestinoId}) {
                if (id == null) continue;
                boolean esta = false;
                for (Cuenta c : lista) if (c.id == id) esta = true;
                if (!esta) {
                    Cuenta archivada = db.cuentaDao().getById(id);
                    if (archivada != null) lista.add(archivada);
                }
            }
            runOnUiThread(() -> {
                if (isFinishing()) return;
                cuentas = lista;
                List<String> nombres = new ArrayList<>();
                nombres.add(getString(R.string.fin_sin_cuenta));
                cuentaSeleccionada = 0;
                cuentaDestinoSeleccionada = 0;
                for (int i = 0; i < lista.size(); i++) {
                    nombres.add(lista.get(i).nombre);
                    if (cuentaId != null && lista.get(i).id == cuentaId) cuentaSeleccionada = i + 1;
                    if (cuentaDestinoId != null && lista.get(i).id == cuentaDestinoId) cuentaDestinoSeleccionada = i + 1;
                }
                // Por defecto al crear: la cuenta de efectivo (o la primera si no hay)
                if (cuentaId == null && edicion == null && !lista.isEmpty()) {
                    cuentaSeleccionada = 1;
                    for (int i = 0; i < lista.size(); i++) {
                        if (Cuenta.TIPO_EFECTIVO.equals(lista.get(i).tipo)) {
                            cuentaSeleccionada = i + 1;
                            break;
                        }
                    }
                }
                binding.spCuenta.setAdapter(new ArrayAdapter<>(this, R.layout.item_dropdown, nombres));
                binding.spCuenta.setText(nombres.get(cuentaSeleccionada), false);
                binding.spCuentaDestino.setAdapter(new ArrayAdapter<>(this, R.layout.item_dropdown, nombres));
                binding.spCuentaDestino.setText(nombres.get(cuentaDestinoSeleccionada), false);
            });
        });
    }

    private void elegirFecha() {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(fecha);
        new DatePickerDialog(this, (dp, y, mo, d) -> {
            Calendar sel = Calendar.getInstance();
            sel.setTimeInMillis(fecha);
            sel.set(y, mo, d);
            fecha = sel.getTimeInMillis();
            binding.etFecha.setText(UiFinanzas.fechaCorta(fecha));
        }, c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH)).show();
    }

    private void guardar() {
        double monto;
        try {
            monto = Dinero.redondear(Double.parseDouble(String.valueOf(binding.etMonto.getText()).trim()));
        } catch (NumberFormatException e) {
            monto = 0;
        }
        binding.tilMonto.setError(null);
        binding.tilDescripcion.setError(null);
        if (!Dinero.esPositivo(monto)) {
            binding.tilMonto.setError(getString(R.string.fin_monto_invalido));
            return;
        }
        boolean transferencia = Movimiento.TIPO_TRANSFERENCIA.equals(tipo);
        String descripcion = String.valueOf(binding.etDescripcion.getText()).trim();
        if (descripcion.isEmpty()) {
            if (!transferencia) {
                binding.tilDescripcion.setError(getString(R.string.fin_descripcion_requerida));
                return;
            }
            descripcion = getString(R.string.fin_tipo_transferencia);
        }
        Long cuentaOrigen = idCuenta(cuentaSeleccionada);
        Long cuentaDestino = idCuenta(cuentaDestinoSeleccionada);
        if (transferencia) {
            if (cuentaOrigen == null || cuentaDestino == null) {
                Toast.makeText(this, R.string.fin_transferencia_cuentas_requeridas, Toast.LENGTH_SHORT).show();
                return;
            }
            if (cuentaOrigen.equals(cuentaDestino)) {
                Toast.makeText(this, R.string.fin_transferencia_misma_cuenta, Toast.LENGTH_SHORT).show();
                return;
            }
        } else if (categoriaSeleccionada == null) {
            Toast.makeText(this, R.string.fin_categoria_requerida, Toast.LENGTH_SHORT).show();
            return;
        }

        Movimiento m = edicion != null ? edicion : new Movimiento();
        m.tipo = tipo;
        m.monto = monto;
        m.descripcion = descripcion;
        String notas = String.valueOf(binding.etNotas.getText()).trim();
        m.notas = notas.isEmpty() ? null : notas;
        m.fechaEpoch = fecha;
        m.categoriaId = transferencia ? null : categoriaSeleccionada;
        m.cuentaId = cuentaOrigen;
        m.cuentaDestinoId = transferencia ? cuentaDestino : null;
        m.foto = foto;

        boolean repetir = edicion == null && !transferencia && binding.swRepetir.isChecked();
        String frecuencia = frecuenciaElegida();
        binding.btnGuardar.setEnabled(false);
        executor.execute(() -> {
            FinanzasServicio servicio = new FinanzasServicio(db);
            if (repetir) servicio.guardarConRecurrencia(m, frecuencia);
            else servicio.guardarMovimiento(m);
            // Aviso inmediato si este gasto deja su categoría cerca del límite o por encima
            FinanzasServicio.EstadoPresupuesto presupuesto = Movimiento.TIPO_GASTO.equals(m.tipo)
                    && m.categoriaId != null ? servicio.presupuestoDe(m.categoriaId, m.fechaEpoch) : null;
            String aviso = textoAvisoPresupuesto(presupuesto);
            runOnUiThread(() -> {
                if (aviso != null) {
                    Toast.makeText(this, aviso, Toast.LENGTH_LONG).show();
                } else {
                    Toast.makeText(this, R.string.fin_movimiento_guardado, Toast.LENGTH_SHORT).show();
                }
                finish();
            });
        });
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString(ESTADO_FOTO, foto);
    }

    // ===== Foto del comprobante =====

    private void elegirOrigenFoto() {
        HojaAcciones.de(this, getString(R.string.recibo_adjuntar))
                .accion(R.drawable.ic_photo_camera, R.string.recibo_tomar_foto, () -> {
                    try {
                        lanzadorCamara.launch(Recibos.uriTemporalCamara(this));
                    } catch (android.content.ActivityNotFoundException e) {
                        Toast.makeText(this, R.string.no_app_disponible, Toast.LENGTH_SHORT).show();
                    }
                })
                .accion(R.drawable.ic_image, R.string.recibo_elegir_galeria, () ->
                        lanzadorGaleria.launch(new PickVisualMediaRequest.Builder()
                                .setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly.INSTANCE)
                                .build()))
                .mostrar();
    }

    /** Reduce y guarda la foto en segundo plano; luego la muestra en el formulario. */
    private void procesarFoto(Uri origen, boolean esTemporal) {
        binding.btnAdjuntarFoto.setEnabled(false);
        executor.execute(() -> {
            String nombre = Recibos.guardar(getApplicationContext(), origen);
            if (esTemporal) Recibos.borrarTemporalCamara(getApplicationContext());
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                binding.btnAdjuntarFoto.setEnabled(true);
                if (nombre == null) {
                    Toast.makeText(this, R.string.recibo_error, Toast.LENGTH_SHORT).show();
                    return;
                }
                foto = nombre;
                mostrarFoto();
            });
        });
    }

    private void mostrarFoto() {
        int lado = Math.round(64 * getResources().getDisplayMetrics().density);
        boolean tiene = foto != null && Recibos.mostrarMiniatura(binding.ivFoto, foto, lado);
        if (!tiene) binding.ivFoto.setImageDrawable(null);
        binding.ivFoto.setVisibility(tiene ? View.VISIBLE : View.GONE);
        binding.btnQuitarFoto.setVisibility(tiene ? View.VISIBLE : View.GONE);
        binding.btnAdjuntarFoto.setText(tiene ? R.string.recibo_cambiar : R.string.recibo_adjuntar);
    }

    @Nullable
    private String textoAvisoPresupuesto(@Nullable FinanzasServicio.EstadoPresupuesto e) {
        if (e == null || e.estado == CalculosFinancieros.EstadoPresupuesto.NORMAL) return null;
        if (e.estado == CalculosFinancieros.EstadoPresupuesto.EXCEDIDO) {
            return getString(R.string.fin_aviso_presupuesto_excedido, e.categoria.nombre,
                    UiFinanzas.moneda(e.gastado), UiFinanzas.moneda(e.limite));
        }
        return getString(R.string.fin_aviso_presupuesto_alerta, UiFinanzas.porcentaje(e.porcentaje),
                e.categoria.nombre, UiFinanzas.moneda(e.limite));
    }

    @Nullable
    private Long idCuenta(int indice) {
        return indice > 0 && indice <= cuentas.size() ? cuentas.get(indice - 1).id : null;
    }

    private String frecuenciaElegida() {
        int id = binding.grupoFrecuencia.getCheckedChipId();
        if (id == R.id.chipSemanal) return Recurrente.FREC_SEMANAL;
        if (id == R.id.chipQuincenal) return Recurrente.FREC_QUINCENAL;
        if (id == R.id.chipAnual) return Recurrente.FREC_ANUAL;
        return Recurrente.FREC_MENSUAL;
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        executor.shutdown();
    }
}

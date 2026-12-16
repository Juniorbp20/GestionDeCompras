package com.example.gestiondecompras.servicios;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.example.gestiondecompras.database.AppDatabase;
import com.example.gestiondecompras.models.Abono;
import com.example.gestiondecompras.models.Pedido;
import com.example.gestiondecompras.models.finanzas.CategoriaFin;
import com.example.gestiondecompras.models.finanzas.Cuenta;
import com.example.gestiondecompras.models.finanzas.Movimiento;
import com.example.gestiondecompras.models.finanzas.Presupuesto;
import com.example.gestiondecompras.models.finanzas.Recurrente;
import com.example.gestiondecompras.models.finanzas.TotalPorGrupo;
import com.example.gestiondecompras.utils.Dinero;
import com.example.gestiondecompras.utils.finanzas.CalculosFinancieros;
import com.example.gestiondecompras.utils.finanzas.RecurrenciaUtils;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Reglas de negocio de Finanzas. Métodos síncronos: llamarlos fuera del hilo principal.
 * Recibe la base de datos para poder probarse con una base en memoria.
 */
public class FinanzasServicio {

    // ===== Resultados =====

    /** Total de una categoría en un periodo, con su participación. */
    public static class TotalCategoria {
        public CategoriaFin categoria; // null = sin categoría
        public double total;
        public int cantidad;
        public double porcentaje;
    }

    public static class ResumenPeriodo {
        public double ingresos;
        public double gastos;
        public double balance;
        public double tasaAhorro;
        public int cantidad;
        public double ingresosAnterior;
        public double gastosAnterior;
        @Nullable public Double variacionIngresos;
        @Nullable public Double variacionGastos;
        public double promedioDiarioGasto;
        public List<TotalCategoria> gastosPorCategoria = new ArrayList<>();
        public List<TotalCategoria> ingresosPorCategoria = new ArrayList<>();
    }

    public static class SaldoCuenta {
        public Cuenta cuenta;
        public double saldo;
    }

    public static class EstadoPresupuesto {
        public CategoriaFin categoria;
        public double limite;
        public double gastado;
        public double porcentaje;
        public CalculosFinancieros.EstadoPresupuesto estado;
    }

    public static class PuntoMes {
        /** "AAAA-MM". */
        public String clave;
        public int anio;
        /** 0-11. */
        public int mes;
        public double ingresos;
        public double gastos;
    }

    /** Totales de una cuenta en un rango. */
    public static class TotalCuenta {
        public Cuenta cuenta; // null = sin cuenta
        public double ingresos;
        public double gastos;
        public double neto;
    }

    /**
     * Ganancia real del negocio en un rango: lo vendido en pedidos (precio al cliente), lo que
     * costó la mercancía, la ganancia de esos pedidos, lo cobrado en el periodo y la ganancia
     * neta tras restar los gastos registrados en Finanzas.
     */
    public static class ResumenNegocio {
        public int pedidos;
        public double ventas;
        public double costo;
        public double gananciaBruta;
        public double cobrado;
        public double gastos;
        public double gananciaNeta;
        /** Ganancia bruta sobre ventas (%), 0 si no hubo ventas. */
        public double margen;
    }

    /** Reporte financiero completo de un rango de fechas. */
    public static class Reporte {
        public long desde;
        public long hasta;
        public double ingresos;
        public double gastos;
        public double balance;
        public double tasaAhorro;
        public int cantidad;
        public List<TotalCategoria> gastosPorCategoria = new ArrayList<>();
        public List<TotalCategoria> ingresosPorCategoria = new ArrayList<>();
        public List<TotalCuenta> porCuenta = new ArrayList<>();
        public List<PuntoMes> porMes = new ArrayList<>();
        public List<Movimiento> mayoresGastos = new ArrayList<>();
        public ResumenNegocio negocio = new ResumenNegocio();
        /** Estado actual (no depende del rango) de las metas de ahorro y de las deudas. */
        public List<com.example.gestiondecompras.models.finanzas.Meta> metas = new ArrayList<>();
        public double totalDebo;
        public double totalMeDeben;
    }

    private final AppDatabase db;

    public FinanzasServicio(@NonNull AppDatabase db) {
        this.db = db;
    }

    // ===== Cuentas predeterminadas =====

    private static final String PREFS = "finanzas_prefs";
    private static final String CLAVE_CUENTAS_BASE = "cuentas_base_v1";

    /** Nombre y tipo de las cuentas con las que empieza Finanzas. */
    static final String[][] CUENTAS_BASE = {
            {"Efectivo", Cuenta.TIPO_EFECTIVO},
            {"Transferencia", Cuenta.TIPO_BANCO},
            {"Depósito", Cuenta.TIPO_BANCO}
    };

    /**
     * Crea las cuentas base que falten (comparando por nombre). Devuelve cuántas creó.
     * No toca las existentes, aunque estén archivadas.
     */
    public int crearCuentasBase() {
        return db.runInTransaction(() -> {
            int creadas = 0;
            for (String[] base : CUENTAS_BASE) {
                if (db.cuentaDao().buscarPorNombre(base[0]) == null) {
                    Cuenta c = new Cuenta();
                    c.nombre = base[0];
                    c.tipo = base[1];
                    c.saldoInicial = 0;
                    db.cuentaDao().insert(c);
                    creadas++;
                }
            }
            return creadas;
        });
    }

    /**
     * Crea las cuentas base una sola vez por instalación: si el usuario las borra después,
     * no vuelven a aparecer. Llamar fuera del hilo principal.
     */
    public static void asegurarCuentasBase(@NonNull Context context, @NonNull AppDatabase db) {
        SharedPreferences prefs = context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (prefs.getBoolean(CLAVE_CUENTAS_BASE, false)) {
            return;
        }
        new FinanzasServicio(db).crearCuentasBase();
        prefs.edit().putBoolean(CLAVE_CUENTAS_BASE, true).apply();
    }

    // ===== Movimientos =====

    /** Crea o actualiza un movimiento (importe redondeado a centavos). Devuelve su id. */
    public long guardarMovimiento(@NonNull Movimiento m) {
        m.monto = Dinero.redondear(Math.abs(m.monto));
        if (m.esTransferencia()) {
            // Una transferencia solo mueve dinero entre cuentas: no tiene categoría
            m.categoriaId = null;
        } else {
            m.cuentaDestinoId = null;
        }
        if (m.id > 0) {
            db.movimientoDao().update(m);
            return m.id;
        }
        m.id = db.movimientoDao().insert(m);
        return m.id;
    }

    /**
     * Guarda un movimiento nuevo y crea su recurrente: este movimiento es la primera ocurrencia y
     * la siguiente se registrará sola en la fecha que corresponda según la frecuencia.
     */
    public long guardarConRecurrencia(@NonNull Movimiento m, @NonNull String frecuencia) {
        return db.runInTransaction(() -> {
            Calendar c = Calendar.getInstance();
            c.setTimeInMillis(m.fechaEpoch);
            Recurrente r = new Recurrente();
            r.tipo = m.tipo;
            r.monto = Dinero.redondear(Math.abs(m.monto));
            r.descripcion = m.descripcion;
            r.notas = m.notas;
            r.categoriaId = m.categoriaId;
            r.cuentaId = m.cuentaId;
            r.frecuencia = frecuencia;
            r.diaAncla = c.get(Calendar.DAY_OF_MONTH);
            r.proximaFechaEpoch = RecurrenciaUtils.siguienteFecha(m.fechaEpoch, frecuencia, r.diaAncla);
            r.activo = true;
            r.id = db.recurrenteDao().insert(r);
            m.recurrenteId = r.id;
            return guardarMovimiento(m);
        });
    }

    /**
     * Elimina un movimiento. Los ingresos generados por un abono no se eliminan desde Finanzas
     * (se borran al eliminar el abono en el pedido). Devuelve true si se eliminó.
     */
    public boolean eliminarMovimiento(@NonNull Movimiento m) {
        Movimiento actual = db.movimientoDao().getById(m.id);
        if (actual != null && actual.esDeAbono()) {
            return false;
        }
        db.movimientoDao().delete(m);
        return true;
    }

    // ===== Abonos de pedidos =====

    /** Categoría de ingreso donde se registran los abonos de los pedidos. */
    public static final String CATEGORIA_COBROS = "Cobros de pedidos";

    /** Cantidad y total de los abonos que aún no figuran en Finanzas. */
    public static class AbonosPendientes {
        public int cantidad;
        public double total;
    }

    /**
     * Registra en Finanzas el ingreso de un abono (si aún no lo tiene), en la categoría
     * "Cobros de pedidos" y en la cuenta que corresponde a su método de pago.
     * Devuelve el id del movimiento, o -1 si el abono ya tenía su ingreso.
     */
    public long registrarIngresoDeAbono(@NonNull Abono abono, @Nullable Pedido pedido) {
        return db.runInTransaction(() -> {
            if (db.movimientoDao().getPorAbono(abono.id) != null) {
                return -1L;
            }
            Movimiento m = new Movimiento();
            m.tipo = Movimiento.TIPO_INGRESO;
            m.monto = Dinero.redondear(abono.monto);
            m.fechaEpoch = abono.fechaEpoch;
            m.descripcion = descripcionAbono(pedido);
            m.notas = abono.notas != null && !abono.notas.trim().isEmpty() ? abono.notas.trim() : null;
            m.categoriaId = categoriaCobros();
            Cuenta cuenta = cuentaParaMetodo(abono.getMetodo());
            m.cuentaId = cuenta != null ? cuenta.id : null;
            m.abonoId = abono.id;
            m.id = db.movimientoDao().insert(m);
            return m.id;
        });
    }

    /** Abonos registrados antes de enlazar Pedidos con Finanzas. */
    public AbonosPendientes abonosSinIngreso() {
        AbonosPendientes p = new AbonosPendientes();
        for (Abono a : db.abonoDao().getSinMovimiento()) {
            p.cantidad++;
            p.total = Dinero.sumar(p.total, a.monto);
        }
        return p;
    }

    /** Registra como ingresos todos los abonos que aún no figuran en Finanzas. Devuelve cuántos. */
    public int importarAbonosAnteriores() {
        return db.runInTransaction(() -> {
            int creados = 0;
            Map<Long, Pedido> pedidos = new HashMap<>();
            for (Abono a : db.abonoDao().getSinMovimiento()) {
                Pedido pedido = pedidos.get(a.pedidoId);
                if (pedido == null) {
                    pedido = db.pedidoDao().getPedidoById(a.pedidoId);
                    if (pedido != null) pedidos.put(a.pedidoId, pedido);
                }
                if (registrarIngresoDeAbono(a, pedido) > 0) creados++;
            }
            return creados;
        });
    }

    /** "Abono de Ana Lopez · Audífonos" (o "Abono de pedido" si no hay datos del pedido). */
    static String descripcionAbono(@Nullable Pedido pedido) {
        if (pedido == null) return "Abono de pedido";
        String cliente = pedido.clienteNombre != null ? pedido.clienteNombre.trim() : "";
        StringBuilder sb = new StringBuilder(cliente.isEmpty() ? "Abono de pedido" : "Abono de " + cliente);
        String detalle = pedido.articulo != null && !pedido.articulo.trim().isEmpty() ? pedido.articulo.trim()
                : pedido.tiendaNombre != null ? pedido.tiendaNombre.trim() : "";
        if (!detalle.isEmpty()) sb.append(" · ").append(detalle);
        return sb.toString();
    }

    /** Id de la categoría "Cobros de pedidos"; la crea (o la reactiva) si hace falta. */
    long categoriaCobros() {
        CategoriaFin c = db.categoriaFinDao().buscarPorNombre(CategoriaFin.TIPO_INGRESO, CATEGORIA_COBROS);
        if (c != null) {
            if (c.archivada) {
                c.archivada = false;
                db.categoriaFinDao().update(c);
            }
            return c.id;
        }
        c = new CategoriaFin();
        c.nombre = CATEGORIA_COBROS;
        c.tipo = CategoriaFin.TIPO_INGRESO;
        c.colorKey = "verde";
        c.iconoKey = "pagos";
        c.orden = db.categoriaFinDao().ordenMaximo(CategoriaFin.TIPO_INGRESO) + 1;
        return db.categoriaFinDao().insert(c);
    }

    /**
     * Cuenta activa donde entra el dinero de un abono según su método de pago: primero la cuenta
     * con el mismo nombre (p. ej. "Efectivo" o "Transferencia"), después la primera del tipo
     * equivalente y, si no hay ninguna, la primera cuenta activa.
     */
    @Nullable
    Cuenta cuentaParaMetodo(@Nullable String metodo) {
        List<Cuenta> activas = db.cuentaDao().getActivas();
        if (activas.isEmpty()) return null;
        String nombre = metodo != null ? metodo.trim() : Abono.METODO_EFECTIVO;
        for (Cuenta c : activas) {
            if (c.nombre != null && c.nombre.trim().equalsIgnoreCase(nombre)) return c;
        }
        String[] tipos;
        if (Abono.METODO_TRANSFERENCIA.equalsIgnoreCase(nombre)) {
            tipos = new String[]{Cuenta.TIPO_BANCO};
        } else if (Abono.METODO_TARJETA.equalsIgnoreCase(nombre)) {
            tipos = new String[]{Cuenta.TIPO_TARJETA, Cuenta.TIPO_BANCO};
        } else {
            tipos = new String[]{Cuenta.TIPO_EFECTIVO};
        }
        for (String tipo : tipos) {
            for (Cuenta c : activas) {
                if (tipo.equals(c.tipo)) return c;
            }
        }
        return activas.get(0);
    }

    // ===== Resumen y paneles =====

    public ResumenPeriodo resumen(long desde, long hasta, long desdeAnterior, long hastaAnterior) {
        ResumenPeriodo r = new ResumenPeriodo();
        r.ingresos = Dinero.redondear(db.movimientoDao().total(Movimiento.TIPO_INGRESO, desde, hasta));
        r.gastos = Dinero.redondear(db.movimientoDao().total(Movimiento.TIPO_GASTO, desde, hasta));
        r.balance = Dinero.restar(r.ingresos, r.gastos);
        r.tasaAhorro = CalculosFinancieros.tasaAhorro(r.ingresos, r.gastos);
        r.cantidad = db.movimientoDao().cantidad(desde, hasta);
        r.ingresosAnterior = Dinero.redondear(db.movimientoDao().total(Movimiento.TIPO_INGRESO, desdeAnterior, hastaAnterior));
        r.gastosAnterior = Dinero.redondear(db.movimientoDao().total(Movimiento.TIPO_GASTO, desdeAnterior, hastaAnterior));
        r.variacionIngresos = CalculosFinancieros.variacion(r.ingresos, r.ingresosAnterior);
        r.variacionGastos = CalculosFinancieros.variacion(r.gastos, r.gastosAnterior);
        int dias = (int) Math.max(1, Math.round((Math.min(hasta, System.currentTimeMillis()) - desde) / 86_400_000.0));
        r.promedioDiarioGasto = CalculosFinancieros.promedioDiario(r.gastos, dias);
        r.gastosPorCategoria = totalesPorCategoria(Movimiento.TIPO_GASTO, desde, hasta, r.gastos);
        r.ingresosPorCategoria = totalesPorCategoria(Movimiento.TIPO_INGRESO, desde, hasta, r.ingresos);
        return r;
    }

    public List<TotalCategoria> totalesPorCategoria(String tipo, long desde, long hasta, double totalTipo) {
        Map<Long, CategoriaFin> categorias = mapaCategorias();
        List<TotalCategoria> lista = new ArrayList<>();
        for (TotalPorGrupo g : db.movimientoDao().totalesPorCategoria(tipo, desde, hasta)) {
            TotalCategoria t = new TotalCategoria();
            t.categoria = g.grupoId != null ? categorias.get(g.grupoId) : null;
            t.total = Dinero.redondear(g.total);
            t.cantidad = g.cantidad;
            t.porcentaje = CalculosFinancieros.participacion(t.total, totalTipo);
            lista.add(t);
        }
        return lista;
    }

    public List<SaldoCuenta> saldosCuentas(boolean incluirArchivadas) {
        List<SaldoCuenta> lista = new ArrayList<>();
        List<Cuenta> cuentas = incluirArchivadas ? db.cuentaDao().getTodas() : db.cuentaDao().getActivas();
        for (Cuenta c : cuentas) {
            SaldoCuenta s = new SaldoCuenta();
            s.cuenta = c;
            s.saldo = Dinero.sumar(c.saldoInicial, db.cuentaDao().movimientoNeto(c.id));
            lista.add(s);
        }
        return lista;
    }

    /** Estado de los presupuestos en el mes que contiene {@code fechaDelMes}. */
    public List<EstadoPresupuesto> presupuestos(long fechaDelMes) {
        long[] mes = rangoMes(fechaDelMes, 0);
        Map<Long, CategoriaFin> categorias = mapaCategorias();
        List<EstadoPresupuesto> lista = new ArrayList<>();
        for (Presupuesto p : db.presupuestoDao().getTodos()) {
            CategoriaFin cat = categorias.get(p.categoriaId);
            if (cat == null || cat.archivada) {
                continue;
            }
            EstadoPresupuesto e = new EstadoPresupuesto();
            e.categoria = cat;
            e.limite = p.montoMensual;
            e.gastado = Dinero.redondear(db.movimientoDao().gastoDeCategoria(p.categoriaId, mes[0], mes[1]));
            e.porcentaje = CalculosFinancieros.porcentajePresupuesto(e.gastado, e.limite);
            e.estado = CalculosFinancieros.estadoPresupuesto(e.gastado, e.limite);
            lista.add(e);
        }
        lista.sort((a, b) -> Double.compare(b.porcentaje, a.porcentaje));
        return lista;
    }

    /**
     * Estado del presupuesto de una categoría en el mes de {@code fecha}, o null si la categoría
     * no tiene presupuesto. Sirve para avisar en cuanto un gasto lo acerca al límite o lo supera.
     */
    @Nullable
    public EstadoPresupuesto presupuestoDe(long categoriaId, long fecha) {
        Presupuesto p = db.presupuestoDao().getDeCategoria(categoriaId);
        CategoriaFin cat = db.categoriaFinDao().getById(categoriaId);
        if (p == null || cat == null || !Dinero.esPositivo(p.montoMensual)) return null;
        long[] mes = rangoMes(fecha, 0);
        EstadoPresupuesto e = new EstadoPresupuesto();
        e.categoria = cat;
        e.limite = p.montoMensual;
        e.gastado = Dinero.redondear(db.movimientoDao().gastoDeCategoria(categoriaId, mes[0], mes[1]));
        e.porcentaje = CalculosFinancieros.porcentajePresupuesto(e.gastado, e.limite);
        e.estado = CalculosFinancieros.estadoPresupuesto(e.gastado, e.limite);
        return e;
    }

    /** Ingresos y gastos de los últimos {@code meses} meses hasta el mes de {@code fechaFinal} incluido. */
    public List<PuntoMes> evolucionMensual(int meses, long fechaFinal) {
        long[] ultimo = rangoMes(fechaFinal, 0);
        long[] primero = rangoMes(fechaFinal, -(meses - 1));
        Map<String, PuntoMes> puntos = new HashMap<>();
        List<PuntoMes> orden = new ArrayList<>();
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(primero[0]);
        for (int i = 0; i < meses; i++) {
            PuntoMes p = new PuntoMes();
            p.anio = c.get(Calendar.YEAR);
            p.mes = c.get(Calendar.MONTH);
            p.clave = String.format(Locale.US, "%04d-%02d", p.anio, p.mes + 1);
            puntos.put(p.clave, p);
            orden.add(p);
            c.add(Calendar.MONTH, 1);
        }
        for (TotalPorGrupo g : db.movimientoDao().totalesPorMes(primero[0], ultimo[1])) {
            PuntoMes p = puntos.get(g.clave);
            if (p == null) continue;
            if (Movimiento.TIPO_INGRESO.equals(g.tipo)) {
                p.ingresos = Dinero.redondear(g.total);
            } else {
                p.gastos = Dinero.redondear(g.total);
            }
        }
        return orden;
    }

    // ===== Reportes =====

    public Reporte reporte(long desde, long hasta) {
        Reporte r = new Reporte();
        r.desde = desde;
        r.hasta = hasta;
        r.ingresos = Dinero.redondear(db.movimientoDao().total(Movimiento.TIPO_INGRESO, desde, hasta));
        r.gastos = Dinero.redondear(db.movimientoDao().total(Movimiento.TIPO_GASTO, desde, hasta));
        r.balance = Dinero.restar(r.ingresos, r.gastos);
        r.tasaAhorro = CalculosFinancieros.tasaAhorro(r.ingresos, r.gastos);
        r.cantidad = db.movimientoDao().cantidad(desde, hasta);
        r.gastosPorCategoria = totalesPorCategoria(Movimiento.TIPO_GASTO, desde, hasta, r.gastos);
        r.ingresosPorCategoria = totalesPorCategoria(Movimiento.TIPO_INGRESO, desde, hasta, r.ingresos);

        Map<Long, Cuenta> cuentas = mapaCuentas();
        Map<String, TotalCuenta> porCuenta = new java.util.LinkedHashMap<>();
        for (TotalPorGrupo g : db.movimientoDao().totalesPorCuenta(desde, hasta)) {
            String clave = String.valueOf(g.grupoId);
            TotalCuenta t = porCuenta.get(clave);
            if (t == null) {
                t = new TotalCuenta();
                t.cuenta = g.grupoId != null ? cuentas.get(g.grupoId) : null;
                porCuenta.put(clave, t);
            }
            if (Movimiento.TIPO_INGRESO.equals(g.tipo)) t.ingresos = Dinero.redondear(g.total);
            else t.gastos = Dinero.redondear(g.total);
            t.neto = Dinero.restar(t.ingresos, t.gastos);
        }
        r.porCuenta = new ArrayList<>(porCuenta.values());

        // Evolución mensual dentro del rango
        Calendar inicio = Calendar.getInstance();
        inicio.setTimeInMillis(desde);
        Calendar fin = Calendar.getInstance();
        fin.setTimeInMillis(hasta);
        int meses = (fin.get(Calendar.YEAR) - inicio.get(Calendar.YEAR)) * 12
                + fin.get(Calendar.MONTH) - inicio.get(Calendar.MONTH) + 1;
        if (meses >= 1 && meses <= 36) {
            r.porMes = evolucionMensual(meses, hasta);
        }
        r.mayoresGastos = db.movimientoDao().mayores(Movimiento.TIPO_GASTO, desde, hasta, 10);
        r.negocio = negocio(desde, hasta);
        r.metas = db.metaDao().getTodas();
        r.totalDebo = Dinero.redondear(db.deudaDao().totalPendiente(com.example.gestiondecompras.models.finanzas.Deuda.TIPO_DEBO));
        r.totalMeDeben = Dinero.redondear(db.deudaDao().totalPendiente(com.example.gestiondecompras.models.finanzas.Deuda.TIPO_ME_DEBEN));
        return r;
    }

    public ResumenNegocio negocio(long desde, long hasta) {
        ResumenNegocio n = new ResumenNegocio();
        com.example.gestiondecompras.daos.ReporteDao.TotalesPedidos t = db.reporteDao().totalesPedidos(desde, hasta);
        if (t != null) {
            n.pedidos = t.cantidad;
            n.ventas = Dinero.redondear(t.ventas);
            n.costo = Dinero.redondear(t.costo);
            n.gananciaBruta = Dinero.redondear(t.ganancia);
        }
        n.cobrado = Dinero.redondear(db.abonoDao().getTotalRango(desde, hasta));
        n.gastos = Dinero.redondear(db.movimientoDao().total(Movimiento.TIPO_GASTO, desde, hasta));
        n.gananciaNeta = Dinero.restar(n.gananciaBruta, n.gastos);
        n.margen = Dinero.esPositivo(n.ventas) ? Math.round(n.gananciaBruta / n.ventas * 1000.0) / 10.0 : 0;
        return n;
    }

    // ===== Recurrentes =====

    /**
     * Genera los movimientos de los recurrentes vencidos hasta {@code ahora} (incluidos los atrasados)
     * y avanza su próxima fecha. Es idempotente: no duplica un movimiento ya generado para la misma fecha.
     *
     * @return número de movimientos creados
     */
    public int generarRecurrentes(long ahora) {
        return db.runInTransaction(() -> {
            int creados = 0;
            for (Recurrente r : db.recurrenteDao().getVencidos(ahora)) {
                int guardia = 0;
                while (r.proximaFechaEpoch <= ahora && guardia++ < 400) {
                    if (db.movimientoDao().existeGenerado(r.id, r.proximaFechaEpoch) == 0) {
                        Movimiento m = new Movimiento();
                        m.tipo = r.tipo;
                        m.monto = Dinero.redondear(r.monto);
                        m.fechaEpoch = r.proximaFechaEpoch;
                        m.descripcion = r.descripcion;
                        m.notas = r.notas;
                        m.categoriaId = r.categoriaId;
                        m.cuentaId = r.cuentaId;
                        m.recurrenteId = r.id;
                        db.movimientoDao().insert(m);
                        creados++;
                    }
                    r.proximaFechaEpoch = RecurrenciaUtils.siguienteFecha(r.proximaFechaEpoch, r.frecuencia, r.diaAncla);
                }
                db.recurrenteDao().update(r);
            }
            return creados;
        });
    }

    // ===== Categorías =====

    /**
     * Elimina la categoría si no tiene movimientos; si los tiene, la archiva para conservar el historial.
     * @return true si se eliminó, false si se archivó
     */
    public boolean eliminarOArchivarCategoria(@NonNull CategoriaFin categoria) {
        return db.runInTransaction(() -> {
            if (db.categoriaFinDao().contarMovimientos(categoria.id) == 0) {
                db.categoriaFinDao().eliminar(categoria.id);
                return true;
            }
            categoria.archivada = true;
            db.categoriaFinDao().update(categoria);
            return false;
        });
    }

    /** Igual que con las categorías: elimina la cuenta si no tiene movimientos, si no la archiva. */
    public boolean eliminarOArchivarCuenta(@NonNull Cuenta cuenta) {
        return db.runInTransaction(() -> {
            if (db.cuentaDao().contarMovimientos(cuenta.id) == 0) {
                db.cuentaDao().eliminar(cuenta.id);
                return true;
            }
            cuenta.archivada = true;
            db.cuentaDao().update(cuenta);
            return false;
        });
    }

    public Map<Long, CategoriaFin> mapaCategorias() {
        Map<Long, CategoriaFin> mapa = new HashMap<>();
        for (CategoriaFin c : db.categoriaFinDao().getTodas()) {
            mapa.put(c.id, c);
        }
        return mapa;
    }

    public Map<Long, Cuenta> mapaCuentas() {
        Map<Long, Cuenta> mapa = new HashMap<>();
        for (Cuenta c : db.cuentaDao().getTodas()) {
            mapa.put(c.id, c);
        }
        return mapa;
    }

    // ===== Fechas =====

    /** [inicio, fin] del mes de {@code fecha} desplazado {@code desplazamiento} meses. */
    public static long[] rangoMes(long fecha, int desplazamiento) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(fecha);
        c.set(Calendar.DAY_OF_MONTH, 1);
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        c.add(Calendar.MONTH, desplazamiento);
        long inicio = c.getTimeInMillis();
        c.add(Calendar.MONTH, 1);
        return new long[]{inicio, c.getTimeInMillis() - 1};
    }
}

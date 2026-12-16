package com.example.gestiondecompras.servicios;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.example.gestiondecompras.daos.TestDb;
import com.example.gestiondecompras.database.AppDatabase;
import com.example.gestiondecompras.models.Abono;
import com.example.gestiondecompras.models.Cliente;
import com.example.gestiondecompras.models.Pedido;
import com.example.gestiondecompras.models.Tarjeta;
import com.example.gestiondecompras.models.finanzas.CategoriaFin;
import com.example.gestiondecompras.models.finanzas.Cuenta;
import com.example.gestiondecompras.models.finanzas.Movimiento;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.List;

/** Flujos principales de pedidos: crear, editar, abonar y eliminar. */
@RunWith(AndroidJUnit4.class)
public class PedidosServicioTest {

    private AppDatabase db;
    private PedidosServicio servicio;
    private long clienteId;
    private long tarjetaA;
    private long tarjetaB;

    @Before
    public void setUp() {
        db = TestDb.crear();
        servicio = new PedidosServicio(db);

        Cliente cliente = new Cliente();
        cliente.nombre = "Ana";
        clienteId = db.clienteDao().insert(cliente);
        tarjetaA = db.tarjetaDao().insert(tarjeta("Popular", 1000.0));
        tarjetaB = db.tarjetaDao().insert(tarjeta("BHD", 0.0));
    }

    @After
    public void tearDown() {
        TestDb.cerrar(db);
    }

    private Tarjeta tarjeta(String banco, double deuda) {
        Tarjeta t = new Tarjeta();
        t.banco = banco;
        t.limite = 50000.0;
        t.deudaActual = deuda;
        t.diaCorte = 15;
        return t;
    }

    private Pedido pedido(long tarjetaId, double compra, double ganancia) {
        Pedido p = new Pedido();
        p.clienteId = clienteId;
        p.setClienteNombre("Ana");
        p.tarjetaId = tarjetaId;
        p.montoCompra = compra;
        p.ganancia = ganancia;
        p.totalGeneral = compra + ganancia;
        p.estado = Pedido.ESTADO_PENDIENTE;
        return p;
    }

    private double deuda(long tarjetaId) {
        return db.tarjetaDao().getTarjetaById(tarjetaId).getDeudaActual();
    }

    @Test
    public void crearPedido_sumaLaCompraALaDeudaYGuardaElAbonoInicial() {
        long id = servicio.guardarPedido(pedido(tarjetaA, 500.0, 100.0), 200.0, Abono.METODO_EFECTIVO);

        assertEquals(1500.0, deuda(tarjetaA), 0.0);
        assertEquals(200.0, db.abonoDao().getTotalAbonado(id), 0.0);
    }

    @Test
    public void editarMonto_ajustaSoloLaDiferencia() {
        Pedido p = pedido(tarjetaA, 500.0, 100.0);
        servicio.guardarPedido(p, 0, null);

        p.montoCompra = 650.0;
        servicio.guardarPedido(p, 0, null);

        assertEquals(1650.0, deuda(tarjetaA), 0.0);
    }

    @Test
    public void cambiarDeTarjeta_mueveLaCompraALaNuevaTarjeta() {
        Pedido p = pedido(tarjetaA, 500.0, 100.0);
        servicio.guardarPedido(p, 0, null);

        p.tarjetaId = tarjetaB;
        servicio.guardarPedido(p, 0, null);

        assertEquals(1000.0, deuda(tarjetaA), 0.0);
        assertEquals(500.0, deuda(tarjetaB), 0.0);
    }

    @Test
    public void eliminarPedido_descuentaLaCompraYBorraSusAbonos() {
        Pedido p = pedido(tarjetaA, 500.0, 100.0);
        long id = servicio.guardarPedido(p, 100.0, null);

        servicio.eliminarPedido(p);

        assertEquals(1000.0, deuda(tarjetaA), 0.0);
        assertNull(db.pedidoDao().getPedidoById(id));
        assertEquals(0.0, db.abonoDao().getTotalAbonado(id), 0.0);
    }

    @Test
    public void registrarAbonos_marcaPagadoAlSaldarConImportesDecimales() {
        Pedido p = pedido(tarjetaA, 0.1, 0.2); // total 0.30000000000000004 en double
        long id = servicio.guardarPedido(p, 0, null);

        servicio.registrarAbono(p, 0.1, Abono.METODO_EFECTIVO, "");
        assertEquals(Pedido.ESTADO_PENDIENTE, db.pedidoDao().getPedidoById(id).estado);

        servicio.registrarAbono(p, 0.2, Abono.METODO_EFECTIVO, "");
        assertEquals(Pedido.ESTADO_PAGADO, db.pedidoDao().getPedidoById(id).estado);
    }

    @Test
    public void eliminarAbono_devuelveElPedidoAPendiente() {
        Pedido p = pedido(tarjetaA, 500.0, 100.0);
        long id = servicio.guardarPedido(p, 0, null);
        servicio.registrarAbono(p, 600.0, Abono.METODO_EFECTIVO, "");
        assertEquals(Pedido.ESTADO_PAGADO, db.pedidoDao().getPedidoById(id).estado);

        List<Abono> abonos = db.abonoDao().getAbonosPorPedido(id);
        servicio.eliminarAbono(p, abonos.get(0));

        assertEquals(Pedido.ESTADO_PENDIENTE, db.pedidoDao().getPedidoById(id).estado);
    }

    // ===== Abonos en Finanzas =====

    private long cuenta(String nombre, String tipo) {
        Cuenta c = new Cuenta();
        c.nombre = nombre;
        c.tipo = tipo;
        return db.cuentaDao().insert(c);
    }

    private List<Movimiento> ingresosDeAbonos() {
        List<Movimiento> lista = new java.util.ArrayList<>();
        for (Movimiento m : db.movimientoDao().recientes(100)) {
            if (m.esDeAbono()) lista.add(m);
        }
        return lista;
    }

    @Test
    public void abonos_seRegistranComoIngresosEnLaCuentaDeSuMetodo() {
        long efectivo = cuenta("Efectivo", Cuenta.TIPO_EFECTIVO);
        long transferencia = cuenta("Transferencia", Cuenta.TIPO_BANCO);

        Pedido p = pedido(tarjetaA, 500.0, 100.0);
        p.articulo = "Audífonos";
        long id = servicio.guardarPedido(p, 200.0, Abono.METODO_EFECTIVO);
        servicio.registrarAbono(db.pedidoDao().getPedidoById(id), 150.0, Abono.METODO_TRANSFERENCIA, "parte");

        List<Movimiento> ingresos = ingresosDeAbonos();
        assertEquals(2, ingresos.size());
        CategoriaFin cobros = db.categoriaFinDao().buscarPorNombre(CategoriaFin.TIPO_INGRESO,
                FinanzasServicio.CATEGORIA_COBROS);
        for (Movimiento m : ingresos) {
            assertEquals(Movimiento.TIPO_INGRESO, m.tipo);
            assertEquals(Long.valueOf(cobros.id), m.categoriaId);
            assertEquals("Abono de Ana · Audífonos", m.descripcion);
            if (m.monto == 200.0) assertEquals(Long.valueOf(efectivo), m.cuentaId);
            else {
                assertEquals(150.0, m.monto, 0.0);
                assertEquals(Long.valueOf(transferencia), m.cuentaId);
                assertEquals("parte", m.notas);
            }
        }
    }

    @Test
    public void eliminarAbonoOPedido_borraSusIngresosDeFinanzas() {
        cuenta("Efectivo", Cuenta.TIPO_EFECTIVO);
        long id = servicio.guardarPedido(pedido(tarjetaA, 500.0, 100.0), 100.0, Abono.METODO_EFECTIVO);
        Pedido p = db.pedidoDao().getPedidoById(id);
        servicio.registrarAbono(p, 50.0, Abono.METODO_EFECTIVO, null);
        assertEquals(2, ingresosDeAbonos().size());

        Abono abono = db.abonoDao().getAbonosPorPedido(id).get(0);
        servicio.eliminarAbono(p, abono);
        assertEquals(1, ingresosDeAbonos().size());

        servicio.eliminarPedido(db.pedidoDao().getPedidoById(id));
        assertEquals(0, ingresosDeAbonos().size());
    }

    @Test
    public void ingresoDeAbono_noSeEliminaDesdeFinanzas() {
        long id = servicio.guardarPedido(pedido(tarjetaA, 500.0, 100.0), 100.0, Abono.METODO_EFECTIVO);
        Movimiento m = ingresosDeAbonos().get(0);
        assertFalse(new FinanzasServicio(db).eliminarMovimiento(m));
        assertEquals(1, ingresosDeAbonos().size());
        assertEquals(100.0, db.abonoDao().getTotalAbonado(id), 0.0);
    }

    @Test
    public void importarAbonosAnteriores_registraSoloLosQueFaltanUnaVez() {
        cuenta("Efectivo", Cuenta.TIPO_EFECTIVO);
        long id = servicio.guardarPedido(pedido(tarjetaA, 500.0, 100.0), 0, null);
        // Abonos guardados directamente, como los que existían antes del enlace con Finanzas
        for (double monto : new double[]{40.0, 60.5}) {
            Abono a = new Abono();
            a.pedidoId = id;
            a.monto = monto;
            a.fechaEpoch = 1000;
            a.metodo = Abono.METODO_EFECTIVO;
            db.abonoDao().insert(a);
        }
        FinanzasServicio finanzas = new FinanzasServicio(db);
        FinanzasServicio.AbonosPendientes pendientes = finanzas.abonosSinIngreso();
        assertEquals(2, pendientes.cantidad);
        assertEquals(100.5, pendientes.total, 0.0);

        assertEquals(2, finanzas.importarAbonosAnteriores());
        assertEquals(0, finanzas.importarAbonosAnteriores());
        assertEquals(2, ingresosDeAbonos().size());
        assertEquals(1000L, ingresosDeAbonos().get(0).fechaEpoch);
    }

    @Test
    public void pagoCliente_seRepartePorAntiguedadSinExcederElSaldo() {
        Pedido viejo = pedido(tarjetaA, 100.0, 20.0);   // total 120
        viejo.fechaRegistroEpoch = 1000L;
        Pedido nuevo = pedido(tarjetaA, 200.0, 50.0);   // total 250
        nuevo.fechaRegistroEpoch = 2000L;
        long idViejo = servicio.guardarPedido(viejo, 20.0, Abono.METODO_EFECTIVO); // saldo 100
        long idNuevo = servicio.guardarPedido(nuevo, 0, null);                     // saldo 250

        assertEquals(2, servicio.registrarPagoCliente(clienteId, 150.0, Abono.METODO_EFECTIVO, null));
        assertEquals(120.0, db.abonoDao().getTotalAbonado(idViejo), 0.0);
        assertEquals(Pedido.ESTADO_PAGADO, db.pedidoDao().getPedidoById(idViejo).getEstado());
        assertEquals(50.0, db.abonoDao().getTotalAbonado(idNuevo), 0.0);

        // Un monto mayor a lo que debe solo salda lo pendiente
        assertEquals(1, servicio.registrarPagoCliente(clienteId, 999.0, Abono.METODO_EFECTIVO, null));
        assertEquals(250.0, db.abonoDao().getTotalAbonado(idNuevo), 0.0);
        assertEquals(0, servicio.registrarPagoCliente(clienteId, 10.0, Abono.METODO_EFECTIVO, null));
    }
}

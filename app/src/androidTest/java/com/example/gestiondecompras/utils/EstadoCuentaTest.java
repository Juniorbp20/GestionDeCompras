package com.example.gestiondecompras.utils;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.example.gestiondecompras.daos.TestDb;
import com.example.gestiondecompras.database.AppDatabase;
import com.example.gestiondecompras.models.Abono;
import com.example.gestiondecompras.models.Cliente;
import com.example.gestiondecompras.models.Pedido;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class EstadoCuentaTest {

    private AppDatabase db;
    private Cliente cliente;

    @Before
    public void setUp() {
        db = TestDb.crear();
        cliente = new Cliente();
        cliente.nombre = "Ana";
        cliente.apellido = "Lopez";
        cliente.telefono = "8090000000";
        cliente.id = db.clienteDao().insert(cliente);
    }

    @After
    public void tearDown() {
        TestDb.cerrar(db);
    }

    private long pedido(String estado, double total) {
        Pedido p = new Pedido();
        p.clienteId = cliente.id;
        p.clienteNombre = "Ana";
        p.montoCompra = total * 0.8;
        p.ganancia = total * 0.2;
        p.totalGeneral = total;
        p.fechaRegistroEpoch = System.currentTimeMillis();
        p.estado = estado;
        return db.pedidoDao().insert(p);
    }

    private void abonar(long pedidoId, double monto) {
        Abono a = new Abono();
        a.pedidoId = pedidoId;
        a.monto = monto;
        a.fechaEpoch = System.currentTimeMillis();
        a.metodo = Abono.METODO_EFECTIVO;
        db.abonoDao().insert(a);
    }

    @Test
    public void cargar_sumaSoloLosPedidosConSaldo() {
        long conAbono = pedido(Pedido.ESTADO_PENDIENTE, 1000.0);
        abonar(conAbono, 400.0);
        pedido(Pedido.ESTADO_ENTREGADO, 250.0);
        // Pendiente pero ya cubierto con abonos: no debe aparecer
        long saldado = pedido(Pedido.ESTADO_PENDIENTE, 300.0);
        abonar(saldado, 300.0);
        pedido(Pedido.ESTADO_PAGADO, 999.0);

        EstadoCuenta.Datos d = EstadoCuenta.cargar(db, cliente);

        assertEquals("Ana Lopez", d.nombreCliente);
        assertEquals(2, d.pedidos.size());
        assertEquals(1250.0, d.totalCompras, 0.0);
        assertEquals(400.0, d.totalAbonado, 0.0);
        assertEquals(850.0, d.saldoPendiente, 0.0);
    }

    @Test
    public void cargar_clienteSinDeudaEstaAlDia() {
        pedido(Pedido.ESTADO_PAGADO, 500.0);
        assertTrue(EstadoCuenta.cargar(db, cliente).estaAlDia());
    }
}

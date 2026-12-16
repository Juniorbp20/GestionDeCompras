package com.example.gestiondecompras.daos;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.example.gestiondecompras.database.AppDatabase;
import com.example.gestiondecompras.models.finanzas.Deuda;
import com.example.gestiondecompras.models.finanzas.Meta;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.List;

@RunWith(AndroidJUnit4.class)
public class MetasDeudasDaoTest {

    private AppDatabase db;

    @Before
    public void setUp() {
        db = TestDb.crear();
    }

    @After
    public void tearDown() {
        TestDb.cerrar(db);
    }

    private Meta meta(String nombre, double objetivo, double ahorrado) {
        Meta m = new Meta();
        m.nombre = nombre;
        m.objetivo = objetivo;
        m.ahorrado = ahorrado;
        m.id = db.metaDao().insert(m);
        return m;
    }

    private Deuda deuda(String tipo, String persona, double monto, double pagado, long fecha) {
        Deuda d = new Deuda();
        d.tipo = tipo;
        d.persona = persona;
        d.monto = monto;
        d.pagado = pagado;
        d.fechaEpoch = fecha;
        d.id = db.deudaDao().insert(d);
        return d;
    }

    @Test
    public void metas_seOrdenanPorAvanceYLasCumplidasAlFinal() {
        meta("Viaje", 1000, 100);
        meta("Teléfono", 500, 500);
        meta("Laptop", 1000, 600);

        List<Meta> metas = db.metaDao().getTodas();
        assertEquals("Laptop", metas.get(0).nombre);
        assertEquals("Viaje", metas.get(1).nombre);
        assertEquals("Teléfono", metas.get(2).nombre);
        assertTrue(metas.get(2).estaCumplida());
        assertFalse(metas.get(0).estaCumplida());
        assertEquals(400, metas.get(0).getFaltante(), 0.001);
    }

    @Test
    public void deudas_filtranPorTipoYSumanSoloLoPendiente() {
        deuda(Deuda.TIPO_DEBO, "Banco", 1000, 250, 2000);
        deuda(Deuda.TIPO_DEBO, "Juan", 300, 300, 1000);
        deuda(Deuda.TIPO_ME_DEBEN, "Pedro", 200, 50, 1000);

        List<Deuda> debo = db.deudaDao().getPorTipo(Deuda.TIPO_DEBO);
        assertEquals(2, debo.size());
        // Primero la pendiente aunque sea más reciente; la saldada va al final
        assertEquals("Banco", debo.get(0).persona);
        assertTrue(debo.get(1).estaSaldada());
        assertEquals(750, db.deudaDao().totalPendiente(Deuda.TIPO_DEBO), 0.001);
        assertEquals(150, db.deudaDao().totalPendiente(Deuda.TIPO_ME_DEBEN), 0.001);

        db.deudaDao().eliminar(debo.get(0).id);
        assertEquals(0, db.deudaDao().totalPendiente(Deuda.TIPO_DEBO), 0.001);
    }
}

package com.example.gestiondecompras.widgets;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import com.example.gestiondecompras.models.Tarjeta;

import org.junit.Test;

import java.util.Arrays;
import java.util.Calendar;

public class ResumenWidgetTest {

    private static Tarjeta tarjeta(String alias, int diaPago, double deuda) {
        Tarjeta t = new Tarjeta();
        t.alias = alias;
        t.diaPago = diaPago;
        t.deudaActual = deuda;
        return t;
    }

    private static Calendar dia(int anio, int mes, int dia) {
        Calendar c = Calendar.getInstance();
        c.clear();
        c.set(anio, mes, dia, 10, 0);
        return c;
    }

    @Test
    public void proximoPago_eligeLaFechaMasCercanaConDeuda() {
        Calendar hoy = dia(2026, Calendar.DECEMBER, 16);
        ResumenWidget.ProximoPago pago = ResumenWidget.proximoPago(Arrays.asList(
                tarjeta("Visa", 25, 1000.0),
                tarjeta("Sin deuda", 17, 0.0),
                tarjeta("Sin día", 0, 500.0),
                tarjeta("Master", 20, 300.0),
                tarjeta("Ya pasó", 10, 800.0)), hoy);

        assertEquals("Master", pago.tarjeta.alias);
        assertEquals(4, pago.dias);
    }

    @Test
    public void proximoPago_nullSiNingunaTieneDeudaYDia() {
        Calendar hoy = dia(2026, Calendar.DECEMBER, 16);
        assertNull(ResumenWidget.proximoPago(Arrays.asList(tarjeta("A", 0, 100.0), tarjeta("B", 5, 0.0)), hoy));
        assertNull(ResumenWidget.proximoPago(null, hoy));
    }
}

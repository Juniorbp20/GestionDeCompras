package com.example.gestiondecompras.utils;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class RecibosTest {

    @Test
    public void muestreo_reduceSinBajarDelLadoMaximo() {
        assertEquals(1, Recibos.muestreo(1200, 900, 1600));
        assertEquals(1, Recibos.muestreo(3000, 2000, 1600));
        assertEquals(2, Recibos.muestreo(4000, 3000, 1600));
        assertEquals(4, Recibos.muestreo(3000, 6400, 1600));
        assertEquals(16, Recibos.muestreo(4000, 3000, 200));
    }
}

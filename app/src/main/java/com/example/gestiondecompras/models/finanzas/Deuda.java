package com.example.gestiondecompras.models.finanzas;

import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.PrimaryKey;

/** Deuda o préstamo personal: lo que debo a alguien o lo que alguien me debe a mí. */
@Entity(tableName = "fin_deudas")
public class Deuda {

    public static final String TIPO_DEBO = "debo";
    public static final String TIPO_ME_DEBEN = "me_deben";

    @PrimaryKey(autoGenerate = true)
    public long id;
    public String tipo;
    public String persona;
    public String concepto;
    public double monto;
    public double pagado;
    @ColumnInfo(name = "fecha_epoch")
    public long fechaEpoch;

    public boolean esMia() {
        return TIPO_DEBO.equals(tipo);
    }

    public double getPendiente() {
        return Math.max(0, monto - pagado);
    }

    public boolean estaSaldada() {
        return monto > 0 && pagado >= monto - 0.005;
    }
}

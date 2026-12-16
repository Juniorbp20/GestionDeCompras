package com.example.gestiondecompras.models.finanzas;

import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.PrimaryKey;

/** Meta de ahorro: un objetivo con el monto que se ha ido apartando para él. */
@Entity(tableName = "fin_metas")
public class Meta {

    @PrimaryKey(autoGenerate = true)
    public long id;
    public String nombre;
    public double objetivo;
    public double ahorrado;
    @ColumnInfo(name = "fecha_epoch")
    public long fechaEpoch;

    public double getFaltante() {
        return Math.max(0, objetivo - ahorrado);
    }

    public boolean estaCumplida() {
        return objetivo > 0 && ahorrado >= objetivo - 0.005;
    }
}

package com.example.gestiondecompras.models.finanzas;

import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Index;
import androidx.room.PrimaryKey;

import com.example.gestiondecompras.models.Abono;

/**
 * Ingreso, gasto o transferencia entre cuentas registrado en Finanzas.
 *
 * Una transferencia sale de {@link #cuentaId} y entra en {@link #cuentaDestinoId}: cambia el saldo
 * de ambas cuentas, pero no cuenta como ingreso ni como gasto en los resúmenes ni en los reportes.
 *
 * Los ingresos generados por el abono de un pedido guardan su {@link #abonoId}; si el abono se
 * elimina (o su pedido, o el cliente), el ingreso se borra en cascada.
 */
@Entity(tableName = "fin_movimientos",
        foreignKeys = {
                @ForeignKey(entity = CategoriaFin.class, parentColumns = "id",
                        childColumns = "categoria_id", onDelete = ForeignKey.SET_NULL),
                @ForeignKey(entity = Cuenta.class, parentColumns = "id",
                        childColumns = "cuenta_id", onDelete = ForeignKey.SET_NULL),
                @ForeignKey(entity = Cuenta.class, parentColumns = "id",
                        childColumns = "cuenta_destino_id", onDelete = ForeignKey.SET_NULL),
                @ForeignKey(entity = Abono.class, parentColumns = "id",
                        childColumns = "abono_id", onDelete = ForeignKey.CASCADE)
        },
        indices = {@Index("categoria_id"), @Index("cuenta_id"), @Index("fecha_epoch"),
                @Index("cuenta_destino_id"), @Index(value = "abono_id", unique = true)})
public class Movimiento {

    public static final String TIPO_INGRESO = CategoriaFin.TIPO_INGRESO;
    public static final String TIPO_GASTO = CategoriaFin.TIPO_GASTO;
    public static final String TIPO_TRANSFERENCIA = "transferencia";

    @PrimaryKey(autoGenerate = true)
    public long id;
    public String tipo;
    public double monto;
    @ColumnInfo(name = "fecha_epoch")
    public long fechaEpoch;
    public String descripcion;
    public String notas;
    @ColumnInfo(name = "categoria_id")
    public Long categoriaId;
    @ColumnInfo(name = "cuenta_id")
    public Long cuentaId;
    /** Movimiento recurrente que lo generó, si lo hay. */
    @ColumnInfo(name = "recurrente_id")
    public Long recurrenteId;
    /** Cuenta que recibe el dinero (solo en transferencias). */
    @ColumnInfo(name = "cuenta_destino_id")
    public Long cuentaDestinoId;
    /** Abono de pedido que generó este ingreso, si lo hay. */
    @ColumnInfo(name = "abono_id")
    public Long abonoId;
    /** Foto del comprobante en files/recibos (opcional). */
    public String foto;

    public boolean esIngreso() {
        return TIPO_INGRESO.equals(tipo);
    }

    public boolean esTransferencia() {
        return TIPO_TRANSFERENCIA.equals(tipo);
    }

    /** true si lo generó un abono de pedido (se gestiona desde el pedido). */
    public boolean esDeAbono() {
        return abonoId != null;
    }

    /**
     * Monto con signo: positivo para ingresos, negativo para gastos y 0 para transferencias
     * (no cambian el total, solo mueven dinero entre cuentas).
     */
    public double montoConSigno() {
        if (esTransferencia()) return 0;
        return esIngreso() ? monto : -monto;
    }
}

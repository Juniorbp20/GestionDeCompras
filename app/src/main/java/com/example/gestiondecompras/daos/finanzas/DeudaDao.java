package com.example.gestiondecompras.daos.finanzas;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.Query;
import androidx.room.Update;

import com.example.gestiondecompras.models.finanzas.Deuda;

import java.util.List;

@Dao
public interface DeudaDao {
    @Insert
    long insert(Deuda deuda);

    @Update
    int update(Deuda deuda);

    @Query("DELETE FROM fin_deudas WHERE id = :id")
    int eliminar(long id);

    /** Deudas de un tipo: primero las pendientes (las más antiguas arriba) y al final las saldadas. */
    @Query("SELECT * FROM fin_deudas WHERE tipo = :tipo ORDER BY (pagado >= monto), fecha_epoch")
    List<Deuda> getPorTipo(String tipo);

    /** Total pendiente de un tipo de deuda. */
    @Query("SELECT COALESCE(SUM(CASE WHEN monto > pagado THEN monto - pagado ELSE 0 END), 0) "
            + "FROM fin_deudas WHERE tipo = :tipo")
    double totalPendiente(String tipo);
}

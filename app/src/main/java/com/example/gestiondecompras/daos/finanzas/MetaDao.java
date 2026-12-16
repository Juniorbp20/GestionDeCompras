package com.example.gestiondecompras.daos.finanzas;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.Query;
import androidx.room.Update;

import com.example.gestiondecompras.models.finanzas.Meta;

import java.util.List;

@Dao
public interface MetaDao {
    @Insert
    long insert(Meta meta);

    @Update
    int update(Meta meta);

    @Query("DELETE FROM fin_metas WHERE id = :id")
    int eliminar(long id);

    /** Primero las metas en curso (las más avanzadas arriba) y al final las cumplidas. */
    @Query("SELECT * FROM fin_metas ORDER BY (ahorrado >= objetivo), "
            + "CASE WHEN objetivo > 0 THEN ahorrado / objetivo ELSE 0 END DESC, nombre")
    List<Meta> getTodas();
}

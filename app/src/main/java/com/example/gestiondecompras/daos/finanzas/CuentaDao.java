package com.example.gestiondecompras.daos.finanzas;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.Query;
import androidx.room.Update;

import com.example.gestiondecompras.models.finanzas.Cuenta;

import java.util.List;

@Dao
public interface CuentaDao {
    @Insert
    long insert(Cuenta cuenta);

    @Update
    int update(Cuenta cuenta);

    @Query("DELETE FROM fin_cuentas WHERE id = :id")
    int eliminar(long id);

    @Query("SELECT * FROM fin_cuentas WHERE id = :id LIMIT 1")
    Cuenta getById(long id);

    @Query("SELECT * FROM fin_cuentas ORDER BY archivada, nombre")
    List<Cuenta> getTodas();

    @Query("SELECT * FROM fin_cuentas WHERE archivada = 0 ORDER BY nombre")
    List<Cuenta> getActivas();

    /** Busca una cuenta (activa o archivada) por nombre, sin distinguir mayúsculas ni espacios. */
    @Query("SELECT * FROM fin_cuentas WHERE TRIM(LOWER(nombre)) = TRIM(LOWER(:nombre)) LIMIT 1")
    Cuenta buscarPorNombre(String nombre);

    @Query("SELECT COUNT(*) FROM fin_movimientos WHERE cuenta_id = :id OR cuenta_destino_id = :id")
    int contarMovimientos(long id);

    /**
     * Variación del saldo de la cuenta (sin el saldo inicial): ingresos menos gastos, menos las
     * transferencias que salen de ella y más las que entran.
     */
    @Query("SELECT COALESCE((SELECT SUM(CASE WHEN tipo = 'ingreso' THEN monto ELSE -monto END) "
            + "FROM fin_movimientos WHERE cuenta_id = :id), 0) "
            + "+ COALESCE((SELECT SUM(monto) FROM fin_movimientos "
            + "WHERE tipo = 'transferencia' AND cuenta_destino_id = :id), 0)")
    double movimientoNeto(long id);
}

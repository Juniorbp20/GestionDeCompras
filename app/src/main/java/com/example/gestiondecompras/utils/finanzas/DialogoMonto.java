package com.example.gestiondecompras.utils.finanzas;

import android.app.Activity;
import android.widget.EditText;

import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.appcompat.app.AlertDialog;

import com.example.gestiondecompras.R;
import com.example.gestiondecompras.databinding.DialogFinMontoBinding;
import com.example.gestiondecompras.utils.Dinero;

/** Diálogo sencillo para pedir un monto (aportar a una meta, registrar el pago de una deuda...). */
public final class DialogoMonto {

    public interface AlAceptar {
        void con(double monto);
    }

    private DialogoMonto() { }

    /** Lee un monto de un campo de texto; devuelve 0 si está vacío o no es un número. */
    public static double leer(EditText campo) {
        try {
            return Dinero.redondear(Double.parseDouble(String.valueOf(campo.getText()).trim().replace(",", "")));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /**
     * Muestra el diálogo. Si {@code maximo} no es nulo, no deja aceptar un monto mayor y lo
     * propone como valor inicial.
     */
    public static void mostrar(Activity activity, String titulo, @Nullable String info,
                               @Nullable Double maximo, @StringRes int textoBoton, AlAceptar alAceptar) {
        DialogFinMontoBinding d = DialogFinMontoBinding.inflate(activity.getLayoutInflater());
        if (info != null) d.tvInfo.setText(info);
        else d.tvInfo.setVisibility(android.view.View.GONE);
        AlertDialog dialogo = new AlertDialog.Builder(activity)
                .setTitle(titulo)
                .setView(d.getRoot())
                .setPositiveButton(textoBoton, null)
                .setNegativeButton(R.string.accion_cancelar, null)
                .create();
        dialogo.setOnShowListener(x -> {
            d.etMonto.requestFocus();
            dialogo.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                double monto = leer(d.etMonto);
                if (!Dinero.esPositivo(monto)) {
                    d.tilMonto.setError(activity.getString(R.string.fin_monto_invalido));
                    return;
                }
                if (maximo != null && Dinero.mayorQue(monto, maximo)) {
                    d.tilMonto.setError(activity.getString(R.string.fin_monto_maximo, UiFinanzas.moneda(maximo)));
                    return;
                }
                dialogo.dismiss();
                alAceptar.con(monto);
            });
        });
        dialogo.show();
    }
}

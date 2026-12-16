package com.example.gestiondecompras.utils;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;

import com.example.gestiondecompras.BuildConfig;
import com.example.gestiondecompras.R;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

/**
 * Pantalla "Novedades": tras actualizar la app se muestra una sola vez la lista de cambios de la
 * versión instalada (R.array.novedades_items). En una instalación nueva no se muestra: ahí
 * aparece el tutorial de bienvenida.
 */
public final class Novedades {

    private static final String PREFS = "settings";
    private static final String CLAVE_VERSION = "novedades_version_vista";

    private Novedades() {
    }

    /** Marca las novedades de esta versión como vistas (p. ej. en la primera instalación). */
    public static void marcarVistas(@NonNull Context context) {
        prefs(context).edit().putString(CLAVE_VERSION, BuildConfig.VERSION_NAME).apply();
    }

    /**
     * Muestra las novedades si la versión instalada aún no se había visto. Devuelve true si se
     * mostraron; {@code alCerrar} se ejecuta al cerrarlas (o enseguida si no había nada que mostrar).
     */
    public static boolean mostrarSiCorresponde(@NonNull Activity activity, @NonNull Runnable alCerrar) {
        if (BuildConfig.VERSION_NAME.equals(prefs(activity).getString(CLAVE_VERSION, null))) {
            alCerrar.run();
            return false;
        }
        String[] items = activity.getResources().getStringArray(R.array.novedades_items);
        // Se marca al mostrarlas para que no se repitan si la pantalla se recrea
        marcarVistas(activity);
        if (items.length == 0) {
            alCerrar.run();
            return false;
        }
        StringBuilder texto = new StringBuilder();
        for (String item : items) {
            if (texto.length() > 0) texto.append("\n\n");
            texto.append("•  ").append(item);
        }
        new MaterialAlertDialogBuilder(activity)
                .setTitle(activity.getString(R.string.novedades_titulo, BuildConfig.VERSION_NAME))
                .setMessage(texto)
                .setPositiveButton(R.string.novedades_entendido, null)
                .setOnDismissListener(d -> alCerrar.run())
                .show();
        return true;
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}

package com.example.gestiondecompras.utils;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.net.Uri;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.WorkerThread;
import androidx.core.content.FileProvider;
import androidx.core.content.res.ResourcesCompat;

import com.example.gestiondecompras.R;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Locale;

/**
 * Base de las imágenes tipo comprobante que se envían a los clientes (resumen del pedido,
 * estado de cuenta): cabecera marino con filete dorado, tarjeta blanca con el contenido y pie.
 * Las subclases solo dibujan el contenido de la tarjeta en {@link #contenido()}.
 */
abstract class ComprobanteImagen {

    static final int ANCHO = 1080;
    static final int MARGEN = 72;
    private static final int ALTO_MAXIMO = 6000;
    static final float ARRIBA_TARJETA = 310;

    static final int MARINO = Color.rgb(20, 33, 61);
    static final int DORADO = Color.rgb(184, 144, 31);
    static final int DORADO_CLARO = Color.rgb(226, 194, 106);
    static final int FONDO = Color.rgb(247, 245, 240);
    static final int TARJETA = Color.WHITE;
    static final int TEXTO = Color.rgb(26, 31, 46);
    static final int GRIS = Color.rgb(107, 112, 128);
    static final int LINEA = Color.rgb(236, 231, 220);
    static final int VERDE = Color.rgb(31, 138, 91);
    static final int ROJO = Color.rgb(192, 57, 43);

    final Context context;
    final Paint texto = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Paint relleno = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Typeface regular;
    final Typeface semibold;
    final Typeface negrita;
    Canvas canvas;
    float y;

    ComprobanteImagen(Context context) {
        this.context = context;
        regular = fuente(R.font.inter_regular, Typeface.NORMAL);
        semibold = fuente(R.font.inter_semibold, Typeface.BOLD);
        negrita = fuente(R.font.inter_bold, Typeface.BOLD);
    }

    private Typeface fuente(int id, int estiloRespaldo) {
        try {
            Typeface t = ResourcesCompat.getFont(context, id);
            if (t != null) return t;
        } catch (RuntimeException ignored) {
            // Se usa la fuente del sistema
        }
        return Typeface.create(Typeface.SANS_SERIF, estiloRespaldo);
    }

    /** Dibuja el contenido de la tarjeta empezando en {@link #ARRIBA_TARJETA} y devuelve dónde termina. */
    abstract float contenido();

    /**
     * Dibuja en dos pasadas: la primera, sobre un lienzo mínimo, solo mide el alto del
     * contenido; la segunda pinta la imagen con su tamaño exacto (sin reservar memoria de más).
     */
    Bitmap generar(String titulo, String subtitulo) {
        Bitmap medida = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888);
        canvas = new Canvas(medida);
        float abajo = contenido();
        medida.recycle();

        int alto = (int) Math.min(ALTO_MAXIMO, abajo + 190);
        Bitmap lienzo = Bitmap.createBitmap(ANCHO, alto, Bitmap.Config.ARGB_8888);
        canvas = new Canvas(lienzo);
        canvas.drawColor(FONDO);

        // Cabecera marino con filete dorado
        relleno.setColor(MARINO);
        canvas.drawRect(0, 0, ANCHO, 250, relleno);
        relleno.setColor(DORADO);
        canvas.drawRect(0, 250, ANCHO, 258, relleno);
        escribir(titulo, MARGEN, 118, 58, Color.WHITE, negrita);
        escribir(subtitulo, MARGEN, 182, 32, DORADO_CLARO, regular);

        // Tarjeta blanca con borde
        RectF tarjeta = new RectF(MARGEN - 24, ARRIBA_TARJETA, ANCHO - MARGEN + 24, abajo);
        relleno.setColor(TARJETA);
        canvas.drawRoundRect(tarjeta, 36, 36, relleno);
        relleno.setColor(LINEA);
        relleno.setStyle(Paint.Style.STROKE);
        relleno.setStrokeWidth(2);
        canvas.drawRoundRect(tarjeta, 36, 36, relleno);
        relleno.setStyle(Paint.Style.FILL);

        contenido();

        // Pie
        y = abajo + 80;
        escribirCentro(context.getString(R.string.resumen_imagen_gracias), ANCHO / 2f, y, 32, TEXTO, semibold);
        y += 48;
        escribirCentro(context.getString(R.string.resumen_imagen_pie), ANCHO / 2f, y, 26, GRIS, regular);
        return lienzo;
    }

    // ===== Piezas de dibujo =====

    void etiqueta(String valor) {
        y += 8;
        texto.setLetterSpacing(0.1f);
        escribir(valor.toUpperCase(Locale.getDefault()), MARGEN, y, 24, GRIS, semibold);
        texto.setLetterSpacing(0f);
    }

    void separador() {
        y += 30;
        relleno.setColor(LINEA);
        canvas.drawRect(MARGEN, y, ANCHO - MARGEN, y + 2, relleno);
        y += 20;
    }

    void fila(String etiqueta, String valor, int colorValor) {
        y += 60;
        escribir(etiqueta, MARGEN, y, 32, GRIS, regular);
        escribirDerecha(recortar(valor, 32, semibold), ANCHO - MARGEN, y, 32, colorValor, semibold);
    }

    /** Recuadro destacado (verde si está saldado, rojo si hay deuda) con un título y un importe. */
    float cajaSaldo(String titulo, String importe, boolean saldado) {
        y += 50;
        int color = saldado ? VERDE : ROJO;
        relleno.setColor(saldado ? Color.rgb(228, 244, 236) : Color.rgb(251, 234, 231));
        canvas.drawRoundRect(new RectF(MARGEN - 8, y, ANCHO - MARGEN + 8, y + 150), 28, 28, relleno);
        escribir(titulo, MARGEN + 28, y + 60, 30, color, semibold);
        escribir(importe, MARGEN + 28, y + 118, 46, color, negrita);
        return y + 150 + 40;
    }

    String recortar(String valor, float tam, Typeface tipo) {
        return recortarA(valor, tam, tipo, Math.max(ANCHO - 2 * MARGEN - 280, 600));
    }

    String recortarA(String valor, float tam, Typeface tipo, float maximo) {
        estilo(tam, TEXTO, tipo);
        if (valor == null) return "";
        if (texto.measureText(valor) <= maximo) return valor;
        String s = valor;
        while (s.length() > 1 && texto.measureText(s + "…") > maximo) {
            s = s.substring(0, s.length() - 1);
        }
        return s + "…";
    }

    void estilo(float tam, int color, Typeface tipo) {
        texto.setTextSize(tam);
        texto.setColor(color);
        texto.setTypeface(tipo);
    }

    void escribir(String valor, float x, float base, float tam, int color, Typeface tipo) {
        estilo(tam, color, tipo);
        texto.setTextAlign(Paint.Align.LEFT);
        canvas.drawText(valor, x, base, texto);
    }

    void escribirDerecha(String valor, float x, float base, float tam, int color, Typeface tipo) {
        estilo(tam, color, tipo);
        texto.setTextAlign(Paint.Align.RIGHT);
        canvas.drawText(valor, x, base, texto);
        texto.setTextAlign(Paint.Align.LEFT);
    }

    void escribirCentro(String valor, float x, float base, float tam, int color, Typeface tipo) {
        estilo(tam, color, tipo);
        texto.setTextAlign(Paint.Align.CENTER);
        canvas.drawText(valor, x, base, texto);
        texto.setTextAlign(Paint.Align.LEFT);
    }

    // ===== Archivo y envío =====

    /** Guarda la imagen como PNG en la caché (borrando las anteriores) y devuelve su Uri compartible. */
    @WorkerThread
    static Uri guardar(Context context, Bitmap imagen, String nombreArchivo) throws IOException {
        File carpeta = new File(context.getCacheDir(), "imagenes");
        if (!carpeta.exists() && !carpeta.mkdirs()) throw new IOException("carpeta");
        File[] viejos = carpeta.listFiles();
        if (viejos != null) {
            for (File f : viejos) {
                //noinspection ResultOfMethodCallIgnored
                f.delete();
            }
        }
        File archivo = new File(carpeta, nombreArchivo + ".png");
        try (FileOutputStream out = new FileOutputStream(archivo)) {
            if (!imagen.compress(Bitmap.CompressFormat.PNG, 100, out)) throw new IOException("png");
        } finally {
            imagen.recycle();
        }
        return FileProvider.getUriForFile(context, context.getPackageName() + ".fileprovider", archivo);
    }

    /** Abre el selector para compartir la imagen (WhatsApp, correo…). */
    static void abrirSelector(Context context, @Nullable Uri uri, String asunto, String tituloSelector) {
        if (uri == null) {
            Toast.makeText(context, R.string.resumen_imagen_error, Toast.LENGTH_SHORT).show();
            return;
        }
        Intent intent = new Intent(Intent.ACTION_SEND);
        intent.setType("image/png");
        intent.putExtra(Intent.EXTRA_STREAM, uri);
        intent.putExtra(Intent.EXTRA_SUBJECT, asunto);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            Intent selector = Intent.createChooser(intent, tituloSelector);
            if (!(context instanceof android.app.Activity)) selector.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(selector);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(context, R.string.no_app_disponible, Toast.LENGTH_SHORT).show();
        }
    }

    /**
     * Envía la imagen con un mensaje directamente al chat de WhatsApp del número indicado.
     * Si WhatsApp no está instalado (ni WhatsApp Business), abre el selector normal.
     */
    static void enviarPorWhatsApp(@NonNull Context context, @Nullable Uri uri, @NonNull String numero,
                                  @NonNull String mensaje, String asunto, String tituloSelector) {
        if (uri == null) {
            Toast.makeText(context, R.string.resumen_imagen_error, Toast.LENGTH_SHORT).show();
            return;
        }
        for (String paquete : new String[]{"com.whatsapp", "com.whatsapp.w4b"}) {
            Intent intent = new Intent(Intent.ACTION_SEND);
            intent.setType("image/png");
            intent.setPackage(paquete);
            intent.putExtra(Intent.EXTRA_STREAM, uri);
            intent.putExtra(Intent.EXTRA_TEXT, mensaje);
            // "jid" abre directamente el chat de ese número
            intent.putExtra("jid", numero + "@s.whatsapp.net");
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            if (!(context instanceof android.app.Activity)) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try {
                context.startActivity(intent);
                return;
            } catch (ActivityNotFoundException ignored) {
                // Se prueba la siguiente variante de WhatsApp
            }
        }
        abrirSelector(context, uri, asunto, tituloSelector);
    }
}

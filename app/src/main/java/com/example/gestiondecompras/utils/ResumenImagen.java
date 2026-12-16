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
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.WorkerThread;
import androidx.core.content.FileProvider;
import androidx.core.content.res.ResourcesCompat;

import com.example.gestiondecompras.R;
import com.example.gestiondecompras.database.AppDatabase;
import com.example.gestiondecompras.models.Abono;
import com.example.gestiondecompras.models.Pedido;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Genera el resumen del pedido como imagen (PNG, estilo comprobante) para enviarlo al cliente.
 * Incluye lo que debe y sus abonos; nunca el costo ni la ganancia del negocio.
 */
public final class ResumenImagen {

    private static final int ANCHO = 1080;
    private static final int MARGEN = 72;
    private static final int ALTO_MAXIMO = 4000;
    private static final int MAX_ABONOS = 10;

    private static final int MARINO = Color.rgb(20, 33, 61);
    private static final int DORADO = Color.rgb(184, 144, 31);
    private static final int DORADO_CLARO = Color.rgb(226, 194, 106);
    private static final int FONDO = Color.rgb(247, 245, 240);
    private static final int TARJETA = Color.WHITE;
    private static final int TEXTO = Color.rgb(26, 31, 46);
    private static final int GRIS = Color.rgb(107, 112, 128);
    private static final int LINEA = Color.rgb(236, 231, 220);
    private static final int VERDE = Color.rgb(31, 138, 91);
    private static final int ROJO = Color.rgb(192, 57, 43);

    private final Context context;
    private final Paint texto = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint relleno = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Typeface regular;
    private final Typeface semibold;
    private final Typeface negrita;
    private Canvas canvas;
    private float y;

    private ResumenImagen(Context context) {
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

    /**
     * Lee los abonos del pedido, genera la imagen en segundo plano y abre el selector para
     * compartirla (WhatsApp, correo…).
     */
    public static void compartir(@NonNull Context context, @NonNull Pedido pedido) {
        Context app = context.getApplicationContext();
        Toast.makeText(context, R.string.resumen_imagen_generando, Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            Uri uri = null;
            try {
                AppDatabase db = AppDatabase.getInstance(app);
                List<Abono> abonos = db.abonoDao().getAbonosPorPedido(pedido.getId());
                pedido.totalAbonado = db.abonoDao().getTotalAbonado(pedido.getId());
                uri = guardar(app, new ResumenImagen(app).dibujar(pedido, abonos), pedido);
            } catch (IOException | RuntimeException e) {
                uri = null;
            }
            Uri resultado = uri;
            new Handler(Looper.getMainLooper()).post(() -> abrirSelector(context, pedido, resultado));
        }, "ResumenImagen").start();
    }

    private static void abrirSelector(Context context, Pedido pedido, @Nullable Uri uri) {
        if (uri == null) {
            Toast.makeText(context, R.string.resumen_imagen_error, Toast.LENGTH_SHORT).show();
            return;
        }
        Intent intent = new Intent(Intent.ACTION_SEND);
        intent.setType("image/png");
        intent.putExtra(Intent.EXTRA_STREAM, uri);
        intent.putExtra(Intent.EXTRA_SUBJECT,
                context.getString(R.string.pedido_share_subject, pedido.getClienteNombre()));
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            Intent selector = Intent.createChooser(intent, context.getString(R.string.pedido_enviar_resumen));
            if (!(context instanceof android.app.Activity)) selector.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(selector);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(context, R.string.no_app_disponible, Toast.LENGTH_SHORT).show();
        }
    }

    @WorkerThread
    private static Uri guardar(Context context, Bitmap imagen, Pedido pedido) throws IOException {
        File carpeta = new File(context.getCacheDir(), "imagenes");
        if (!carpeta.exists() && !carpeta.mkdirs()) throw new IOException("carpeta");
        // Se borran los resúmenes anteriores para no acumular archivos
        File[] viejos = carpeta.listFiles();
        if (viejos != null) {
            for (File f : viejos) {
                //noinspection ResultOfMethodCallIgnored
                f.delete();
            }
        }
        File archivo = new File(carpeta, "resumen_pedido_" + pedido.getId() + ".png");
        try (FileOutputStream out = new FileOutputStream(archivo)) {
            if (!imagen.compress(Bitmap.CompressFormat.PNG, 100, out)) throw new IOException("png");
        } finally {
            imagen.recycle();
        }
        return FileProvider.getUriForFile(context, context.getPackageName() + ".fileprovider", archivo);
    }

    // ===== Dibujo =====

    private static final float ARRIBA_TARJETA = 310;

    /**
     * Dibuja en dos pasadas: la primera, sobre un lienzo mínimo, solo mide el alto del
     * contenido; la segunda pinta la imagen con su tamaño exacto (sin reservar memoria de más).
     */
    private Bitmap dibujar(Pedido p, List<Abono> abonos) {
        SimpleDateFormat sdf = new SimpleDateFormat("dd/MM/yyyy", Locale.getDefault());

        Bitmap medida = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888);
        canvas = new Canvas(medida);
        float abajo = contenido(p, abonos, sdf);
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
        escribir(context.getString(R.string.resumen_imagen_titulo), MARGEN, 118, 58, Color.WHITE, negrita);
        escribir(context.getString(R.string.resumen_imagen_fecha, sdf.format(new Date())),
                MARGEN, 182, 32, DORADO_CLARO, regular);

        // Tarjeta blanca con borde
        RectF tarjeta = new RectF(MARGEN - 24, ARRIBA_TARJETA, ANCHO - MARGEN + 24, abajo);
        relleno.setColor(TARJETA);
        canvas.drawRoundRect(tarjeta, 36, 36, relleno);
        relleno.setColor(LINEA);
        relleno.setStyle(Paint.Style.STROKE);
        relleno.setStrokeWidth(2);
        canvas.drawRoundRect(tarjeta, 36, 36, relleno);
        relleno.setStyle(Paint.Style.FILL);

        contenido(p, abonos, sdf);

        // Pie
        y = abajo + 80;
        escribirCentro(context.getString(R.string.resumen_imagen_gracias), ANCHO / 2f, y, 32, TEXTO, semibold);
        y += 48;
        escribirCentro(context.getString(R.string.resumen_imagen_pie), ANCHO / 2f, y, 26, GRIS, regular);
        return lienzo;
    }

    /** Dibuja los datos del pedido dentro de la tarjeta y devuelve dónde termina. */
    private float contenido(Pedido p, List<Abono> abonos, SimpleDateFormat sdf) {
        y = ARRIBA_TARJETA + 40;
        etiqueta(context.getString(R.string.pedido_detalle_cliente));
        y += 58;
        escribir(recortar(p.getClienteNombre(), 52, negrita), MARGEN, y, 52, TEXTO, negrita);
        String tienda = DetallePedido.tiendaYArticulo(p);
        if (!tienda.isEmpty()) {
            y += 52;
            escribir(recortar(tienda, 34, regular), MARGEN, y, 34, GRIS, regular);
        }
        y += 10;
        separador();

        fila(context.getString(R.string.pedido_detalle_fecha_compra),
                p.getFechaRegistro() != null ? sdf.format(p.getFechaRegistro()) : context.getString(R.string.sin_dato), TEXTO);
        fila(context.getString(R.string.pedido_detalle_fecha_entrega),
                p.getFechaEntrega() != null ? sdf.format(p.getFechaEntrega()) : context.getString(R.string.sin_dato), TEXTO);
        if (p.getRastreo() != null && !p.getRastreo().trim().isEmpty()) {
            fila(context.getString(R.string.detalle_seguimiento), p.getRastreo().trim(), TEXTO);
        }
        filaEstado(p.getEstado());
        separador();

        fila(context.getString(R.string.resumen_total), DetallePedido.moneda(p.getTotalGeneral()), TEXTO);
        fila(context.getString(R.string.pedido_detalle_abonado), DetallePedido.moneda(p.getTotalAbonado()), VERDE);

        // Abonos (los más recientes primero)
        if (abonos != null && !abonos.isEmpty()) {
            y += 40;
            etiqueta(context.getString(R.string.resumen_imagen_abonos));
            int mostrados = 0;
            for (Abono a : abonos) {
                y += 46;
                if (mostrados++ >= MAX_ABONOS) {
                    escribir(context.getString(R.string.resumen_imagen_mas_abonos, abonos.size() - MAX_ABONOS),
                            MARGEN, y, 28, GRIS, regular);
                    break;
                }
                String metodo = a.metodo != null && !a.metodo.isEmpty() ? " · " + a.metodo : "";
                escribir(sdf.format(new Date(a.fechaEpoch)) + metodo, MARGEN, y, 30, GRIS, regular);
                escribirDerecha(DetallePedido.moneda(a.monto), ANCHO - MARGEN, y, 30, TEXTO, semibold);
            }
        }

        // Saldo destacado
        y += 50;
        boolean saldado = !Dinero.esPositivo(p.getSaldo());
        int colorSaldo = saldado ? VERDE : ROJO;
        relleno.setColor(saldado ? Color.rgb(228, 244, 236) : Color.rgb(251, 234, 231));
        canvas.drawRoundRect(new RectF(MARGEN - 8, y, ANCHO - MARGEN + 8, y + 150), 28, 28, relleno);
        escribir(context.getString(saldado ? R.string.resumen_imagen_saldado : R.string.resumen_imagen_saldo),
                MARGEN + 28, y + 60, 30, colorSaldo, semibold);
        escribir(DetallePedido.moneda(p.getSaldo()), MARGEN + 28, y + 118, 46, colorSaldo, negrita);
        return y + 150 + 40;
    }

    private void etiqueta(String valor) {
        y += 8;
        texto.setLetterSpacing(0.1f);
        escribir(valor.toUpperCase(Locale.getDefault()), MARGEN, y, 24, GRIS, semibold);
        texto.setLetterSpacing(0f);
    }

    private void separador() {
        y += 30;
        relleno.setColor(LINEA);
        canvas.drawRect(MARGEN, y, ANCHO - MARGEN, y + 2, relleno);
        y += 20;
    }

    private void fila(String etiqueta, String valor, int colorValor) {
        y += 60;
        escribir(etiqueta, MARGEN, y, 32, GRIS, regular);
        escribirDerecha(recortar(valor, 32, semibold), ANCHO - MARGEN, y, 32, colorValor, semibold);
    }

    private void filaEstado(String estado) {
        y += 60;
        escribir(context.getString(R.string.resumen_estado), MARGEN, y, 32, GRIS, regular);
        String valor = estado != null ? estado.toUpperCase(Locale.getDefault()) : "";
        estilo(24, Color.WHITE, semibold);
        float ancho = texto.measureText(valor) + 44;
        relleno.setColor(context.getColor(DetallePedido.colorEstado(estado)));
        float derecha = ANCHO - MARGEN;
        canvas.drawRoundRect(new RectF(derecha - ancho, y - 38, derecha, y + 12), 25, 25, relleno);
        texto.setTextAlign(Paint.Align.CENTER);
        canvas.drawText(valor, derecha - ancho / 2f, y - 4, texto);
        texto.setTextAlign(Paint.Align.LEFT);
    }

    private String recortar(String valor, float tam, Typeface tipo) {
        estilo(tam, TEXTO, tipo);
        float maximo = ANCHO - 2 * MARGEN - 280;
        if (valor == null) return "";
        if (texto.measureText(valor) <= Math.max(maximo, 600)) return valor;
        String s = valor;
        while (s.length() > 1 && texto.measureText(s + "…") > Math.max(maximo, 600)) {
            s = s.substring(0, s.length() - 1);
        }
        return s + "…";
    }

    private void estilo(float tam, int color, Typeface tipo) {
        texto.setTextSize(tam);
        texto.setColor(color);
        texto.setTypeface(tipo);
    }

    private void escribir(String valor, float x, float base, float tam, int color, Typeface tipo) {
        estilo(tam, color, tipo);
        texto.setTextAlign(Paint.Align.LEFT);
        canvas.drawText(valor, x, base, texto);
    }

    private void escribirDerecha(String valor, float x, float base, float tam, int color, Typeface tipo) {
        estilo(tam, color, tipo);
        texto.setTextAlign(Paint.Align.RIGHT);
        canvas.drawText(valor, x, base, texto);
        texto.setTextAlign(Paint.Align.LEFT);
    }

    private void escribirCentro(String valor, float x, float base, float tam, int color, Typeface tipo) {
        estilo(tam, color, tipo);
        texto.setTextAlign(Paint.Align.CENTER);
        canvas.drawText(valor, x, base, texto);
        texto.setTextAlign(Paint.Align.LEFT);
    }
}

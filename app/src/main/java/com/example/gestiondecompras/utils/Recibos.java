package com.example.gestiondecompras.utils;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ImageDecoder;
import android.net.Uri;
import android.os.Build;
import android.widget.ImageView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.WorkerThread;
import androidx.core.content.FileProvider;

import com.example.gestiondecompras.R;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Set;

/**
 * Fotos de recibos de los pedidos. Se guardan reducidas (JPEG, lado mayor 1600 px) en
 * {@code files/recibos}; el pedido solo guarda el nombre del archivo.
 */
public final class Recibos {

    private static final String CARPETA = "recibos";
    private static final String TEMPORAL_CAMARA = "camara_tmp.jpg";
    private static final int LADO_MAXIMO = 1600;
    private static final int CALIDAD_JPEG = 80;
    /** Las fotos sin pedido se conservan un día por si el formulario aún no se ha guardado. */
    private static final long MARGEN_HUERFANOS_MS = 24L * 60 * 60 * 1000;

    private Recibos() {
    }

    @NonNull
    public static File carpeta(@NonNull Context context) {
        File carpeta = new File(context.getFilesDir(), CARPETA);
        if (!carpeta.exists()) {
            //noinspection ResultOfMethodCallIgnored
            carpeta.mkdirs();
        }
        return carpeta;
    }

    @Nullable
    public static File archivo(@NonNull Context context, @Nullable String nombre) {
        if (nombre == null || nombre.trim().isEmpty()) return null;
        File f = new File(carpeta(context), nombre);
        return f.exists() ? f : null;
    }

    @NonNull
    public static Uri uri(@NonNull Context context, @NonNull File archivo) {
        return FileProvider.getUriForFile(context, context.getPackageName() + ".fileprovider", archivo);
    }

    /** Archivo temporal donde la cámara deja la foto antes de reducirla. */
    @NonNull
    public static Uri uriTemporalCamara(@NonNull Context context) {
        return uri(context, new File(carpeta(context), TEMPORAL_CAMARA));
    }

    public static void borrarTemporalCamara(@NonNull Context context) {
        //noinspection ResultOfMethodCallIgnored
        new File(carpeta(context), TEMPORAL_CAMARA).delete();
    }

    /**
     * Copia la imagen reducida a la carpeta de recibos y devuelve el nombre del archivo,
     * o null si no se pudo leer.
     */
    @WorkerThread
    @Nullable
    public static String guardar(@NonNull Context context, @NonNull Uri origen) {
        Bitmap bitmap = null;
        try {
            bitmap = decodificar(context, origen);
            if (bitmap == null) return null;
            String nombre = "recibo_" + System.currentTimeMillis() + ".jpg";
            File destino = new File(carpeta(context), nombre);
            try (FileOutputStream out = new FileOutputStream(destino)) {
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, CALIDAD_JPEG, out)) return null;
            }
            return nombre;
        } catch (IOException | RuntimeException e) {
            return null;
        } finally {
            if (bitmap != null) bitmap.recycle();
        }
    }

    @Nullable
    private static Bitmap decodificar(Context context, Uri origen) throws IOException {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            // ImageDecoder respeta la orientación EXIF de las fotos de la cámara
            ImageDecoder.Source fuente = ImageDecoder.createSource(context.getContentResolver(), origen);
            return ImageDecoder.decodeBitmap(fuente, (decoder, info, src) -> {
                int ancho = info.getSize().getWidth();
                int alto = info.getSize().getHeight();
                float escala = Math.min(1f, (float) LADO_MAXIMO / Math.max(ancho, alto));
                decoder.setTargetSize(Math.max(1, Math.round(ancho * escala)),
                        Math.max(1, Math.round(alto * escala)));
                decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
            });
        }
        BitmapFactory.Options limites = new BitmapFactory.Options();
        limites.inJustDecodeBounds = true;
        try (InputStream in = context.getContentResolver().openInputStream(origen)) {
            BitmapFactory.decodeStream(in, null, limites);
        }
        BitmapFactory.Options opciones = new BitmapFactory.Options();
        opciones.inSampleSize = muestreo(limites.outWidth, limites.outHeight, LADO_MAXIMO);
        try (InputStream in = context.getContentResolver().openInputStream(origen)) {
            return BitmapFactory.decodeStream(in, null, opciones);
        }
    }

    /** Mayor potencia de 2 que deja el lado mayor de la imagen en al menos {@code ladoMaximo}. */
    static int muestreo(int ancho, int alto, int ladoMaximo) {
        int muestra = 1;
        int lado = Math.max(ancho, alto);
        while (lado / (muestra * 2) >= ladoMaximo) {
            muestra *= 2;
        }
        return muestra;
    }

    /** Muestra la foto en el ImageView, reducida al tamaño indicado. */
    public static boolean mostrarMiniatura(@NonNull ImageView vista, @Nullable String nombre, int ladoPx) {
        File f = archivo(vista.getContext(), nombre);
        if (f == null) return false;
        BitmapFactory.Options limites = new BitmapFactory.Options();
        limites.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(f.getPath(), limites);
        BitmapFactory.Options opciones = new BitmapFactory.Options();
        opciones.inSampleSize = muestreo(limites.outWidth, limites.outHeight, Math.max(1, ladoPx));
        Bitmap bitmap = BitmapFactory.decodeFile(f.getPath(), opciones);
        if (bitmap == null) return false;
        vista.setImageBitmap(bitmap);
        return true;
    }

    /** Abre la foto a tamaño completo con el visor de imágenes del teléfono. */
    public static void abrir(@NonNull Context context, @Nullable String nombre) {
        File f = archivo(context, nombre);
        if (f == null) {
            Toast.makeText(context, R.string.recibo_no_encontrado, Toast.LENGTH_SHORT).show();
            return;
        }
        Intent intent = new Intent(Intent.ACTION_VIEW);
        intent.setDataAndType(uri(context, f), "image/jpeg");
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            context.startActivity(intent);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(context, R.string.no_app_disponible, Toast.LENGTH_SHORT).show();
        }
    }

    /**
     * Borra las fotos que ya no pertenecen a ningún pedido (pedido eliminado, foto
     * reemplazada o formulario cancelado). Se respetan las del último día.
     */
    @WorkerThread
    public static int limpiarHuerfanos(@NonNull Context context, @NonNull Set<String> enUso) {
        File[] archivos = carpeta(context).listFiles();
        if (archivos == null) return 0;
        long limite = System.currentTimeMillis() - MARGEN_HUERFANOS_MS;
        int borrados = 0;
        for (File f : archivos) {
            if (!enUso.contains(f.getName()) && f.lastModified() < limite && f.delete()) {
                borrados++;
            }
        }
        return borrados;
    }
}

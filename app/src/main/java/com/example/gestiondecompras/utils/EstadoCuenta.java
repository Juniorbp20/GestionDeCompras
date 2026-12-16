package com.example.gestiondecompras.utils;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.pdf.PdfDocument;
import android.net.Uri;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.WorkerThread;
import androidx.core.content.FileProvider;

import com.example.gestiondecompras.R;
import com.example.gestiondecompras.database.AppDatabase;
import com.example.gestiondecompras.models.Cliente;
import com.example.gestiondecompras.models.Pedido;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Estado de cuenta de un cliente: sus pedidos con saldo pendiente, lo abonado y el total que
 * debe. Se comparte como texto (WhatsApp) o como PDF. Nunca incluye costo ni ganancia.
 */
public final class EstadoCuenta {

    /** Datos del estado de cuenta ya calculados. */
    public static final class Datos {
        public final String nombreCliente;
        public final String telefono;
        public final List<Pedido> pedidos;
        public final double totalCompras;
        public final double totalAbonado;
        public final double saldoPendiente;

        Datos(String nombreCliente, String telefono, List<Pedido> pedidos) {
            this.nombreCliente = nombreCliente;
            this.telefono = telefono;
            this.pedidos = pedidos;
            double compras = 0;
            double abonado = 0;
            double saldo = 0;
            for (Pedido p : pedidos) {
                compras = Dinero.sumar(compras, p.getTotalGeneral());
                abonado = Dinero.sumar(abonado, p.getTotalAbonado());
                saldo = Dinero.sumar(saldo, p.getSaldo());
            }
            this.totalCompras = compras;
            this.totalAbonado = abonado;
            this.saldoPendiente = saldo;
        }

        public boolean estaAlDia() {
            return pedidos.isEmpty();
        }
    }

    private EstadoCuenta() {
    }

    /** Lee de la base de datos los pedidos con saldo del cliente. Llamar fuera del hilo principal. */
    @WorkerThread
    @NonNull
    public static Datos cargar(@NonNull AppDatabase db, @NonNull Cliente cliente) {
        List<Pedido> conSaldo = new ArrayList<>();
        for (Pedido p : db.pedidoDao().getPedidosPendientesDeCliente(cliente.id)) {
            p.totalAbonado = db.abonoDao().getTotalAbonado(p.getId());
            if (Dinero.esPositivo(p.getSaldo())) conSaldo.add(p);
        }
        return new Datos(nombreCompleto(cliente), cliente.telefono, conSaldo);
    }

    public static String nombreCompleto(@NonNull Cliente cliente) {
        String nombre = cliente.nombre != null ? cliente.nombre.trim() : "";
        if (cliente.apellido != null && !cliente.apellido.trim().isEmpty()) {
            nombre = nombre + " " + cliente.apellido.trim();
        }
        return nombre;
    }

    private static String fecha(Long epoch) {
        if (epoch == null || epoch <= 0) return "—";
        return new SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()).format(new Date(epoch));
    }

    private static String descripcion(Pedido p) {
        String texto = DetallePedido.tiendaYArticulo(p);
        return texto.isEmpty() ? "—" : texto;
    }

    /** Texto para enviar por WhatsApp. */
    @NonNull
    public static String texto(@NonNull Context context, @NonNull Datos d) {
        StringBuilder sb = new StringBuilder();
        sb.append(context.getString(R.string.estado_cuenta_titulo_texto, d.nombreCliente)).append('\n');
        sb.append(context.getString(R.string.estado_cuenta_fecha, fecha(System.currentTimeMillis()))).append("\n\n");
        int n = 1;
        for (Pedido p : d.pedidos) {
            sb.append(n++).append(". ").append(fecha(p.fechaRegistroEpoch)).append(" · ").append(descripcion(p)).append('\n');
            sb.append("   ").append(context.getString(R.string.estado_cuenta_linea,
                    DetallePedido.moneda(p.getTotalGeneral()),
                    DetallePedido.moneda(p.getTotalAbonado()),
                    DetallePedido.moneda(p.getSaldo()))).append('\n');
        }
        sb.append('\n').append(context.getString(R.string.estado_cuenta_total_texto,
                DetallePedido.moneda(d.saldoPendiente)));
        return sb.toString();
    }

    /** Abre WhatsApp con el estado de cuenta dirigido al cliente (o el selector si no tiene teléfono). */
    public static void enviarPorWhatsApp(@NonNull Context context, @NonNull Datos d) {
        String numero = ContactoUtils.numeroWhatsApp(d.telefono);
        if (numero.isEmpty()) {
            compartirTexto(context, d);
            return;
        }
        try {
            String texto = java.net.URLEncoder.encode(texto(context, d), "UTF-8");
            context.startActivity(new Intent(Intent.ACTION_VIEW,
                    Uri.parse("https://wa.me/" + numero + "?text=" + texto)));
        } catch (ActivityNotFoundException | java.io.UnsupportedEncodingException e) {
            compartirTexto(context, d);
        }
    }

    public static void compartirTexto(@NonNull Context context, @NonNull Datos d) {
        Intent intent = new Intent(Intent.ACTION_SEND);
        intent.setType("text/plain");
        intent.putExtra(Intent.EXTRA_SUBJECT, context.getString(R.string.estado_cuenta_titulo_texto, d.nombreCliente));
        intent.putExtra(Intent.EXTRA_TEXT, texto(context, d));
        try {
            context.startActivity(Intent.createChooser(intent, context.getString(R.string.estado_cuenta_compartir)));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(context, R.string.no_app_disponible, Toast.LENGTH_SHORT).show();
        }
    }

    // ===== PDF =====

    private static final int ANCHO = 595;
    private static final int ALTO = 842;
    private static final int MARGEN = 40;
    private static final int MARINO = Color.rgb(20, 33, 61);
    private static final int DORADO = Color.rgb(184, 144, 31);
    private static final int GRIS = Color.rgb(107, 112, 128);
    private static final int TEXTO = Color.rgb(26, 31, 46);
    private static final int ROJO = Color.rgb(192, 57, 43);
    private static final int LINEA = Color.rgb(236, 231, 220);

    /** Genera el PDF en la caché y abre el selector para compartirlo. */
    public static void compartirPdf(@NonNull Context context, @NonNull Datos d) {
        PdfDocument doc = new PdfDocument();
        try {
            dibujar(context, doc, d);
            File carpeta = new File(context.getCacheDir(), "pdfs");
            if (!carpeta.exists() && !carpeta.mkdirs()) throw new IOException("carpeta");
            String base = d.nombreCliente.replaceAll("[^\\p{L}\\p{N}]+", "_");
            String marca = new SimpleDateFormat("yyyyMMdd", Locale.US).format(new Date());
            File archivo = new File(carpeta, "estado_cuenta_" + base + "_" + marca + ".pdf");
            try (FileOutputStream out = new FileOutputStream(archivo)) {
                doc.writeTo(out);
            }
            Uri uri = FileProvider.getUriForFile(context, context.getPackageName() + ".fileprovider", archivo);
            Intent intent = new Intent(Intent.ACTION_SEND);
            intent.setType("application/pdf");
            intent.putExtra(Intent.EXTRA_STREAM, uri);
            intent.putExtra(Intent.EXTRA_SUBJECT, context.getString(R.string.estado_cuenta_titulo_texto, d.nombreCliente));
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            context.startActivity(Intent.createChooser(intent, context.getString(R.string.estado_cuenta_compartir)));
        } catch (IOException | IllegalArgumentException e) {
            Toast.makeText(context, R.string.estado_cuenta_error_pdf, Toast.LENGTH_SHORT).show();
        } catch (ActivityNotFoundException e) {
            Toast.makeText(context, R.string.no_app_disponible, Toast.LENGTH_SHORT).show();
        } finally {
            doc.close();
        }
    }

    private static void dibujar(Context context, PdfDocument doc, Datos d) {
        Paint texto = new Paint(Paint.ANTI_ALIAS_FLAG);
        Paint relleno = new Paint(Paint.ANTI_ALIAS_FLAG);
        int numero = 1;
        PdfDocument.Page pagina = doc.startPage(new PdfDocument.PageInfo.Builder(ANCHO, ALTO, numero).create());
        Canvas c = pagina.getCanvas();

        // Cabecera
        relleno.setColor(MARINO);
        c.drawRect(0, 0, ANCHO, 96, relleno);
        relleno.setColor(DORADO);
        c.drawRect(0, 96, ANCHO, 99, relleno);
        estilo(texto, 20, Color.WHITE, true);
        c.drawText(context.getString(R.string.estado_cuenta_titulo), MARGEN, 46, texto);
        estilo(texto, 11, Color.rgb(226, 194, 106), false);
        c.drawText(context.getString(R.string.estado_cuenta_fecha, fecha(System.currentTimeMillis())), MARGEN, 70, texto);

        float y = 136;
        estilo(texto, 9, GRIS, true);
        c.drawText(context.getString(R.string.estado_cuenta_cliente).toUpperCase(Locale.getDefault()), MARGEN, y, texto);
        y += 20;
        estilo(texto, 16, TEXTO, true);
        c.drawText(d.nombreCliente, MARGEN, y, texto);
        if (d.telefono != null && !d.telefono.trim().isEmpty()) {
            y += 16;
            estilo(texto, 10, GRIS, false);
            c.drawText(d.telefono.trim(), MARGEN, y, texto);
        }

        // Columnas: fecha, descripción, total, abonado, saldo
        // Las columnas de importes se alinean a la derecha en x[2], x[3] y x[4]
        float[] x = {MARGEN, MARGEN + 70, ANCHO - MARGEN - 170, ANCHO - MARGEN - 85, ANCHO - MARGEN};
        y += 34;
        y = encabezadoTabla(context, c, texto, relleno, x, y);

        for (Pedido p : d.pedidos) {
            if (y > ALTO - MARGEN - 90) {
                doc.finishPage(pagina);
                pagina = doc.startPage(new PdfDocument.PageInfo.Builder(ANCHO, ALTO, ++numero).create());
                c = pagina.getCanvas();
                y = encabezadoTabla(context, c, texto, relleno, x, MARGEN + 10);
            }
            estilo(texto, 10, TEXTO, false);
            c.drawText(fecha(p.fechaRegistroEpoch), x[0], y, texto);
            c.drawText(recortar(texto, descripcion(p), x[2] - x[1] - 85), x[1], y, texto);
            texto.setTextAlign(Paint.Align.RIGHT);
            c.drawText(DetallePedido.moneda(p.getTotalGeneral()), x[2], y, texto);
            c.drawText(DetallePedido.moneda(p.getTotalAbonado()), x[3], y, texto);
            estilo(texto, 10, ROJO, true);
            texto.setTextAlign(Paint.Align.RIGHT);
            c.drawText(DetallePedido.moneda(p.getSaldo()), x[4], y, texto);
            texto.setTextAlign(Paint.Align.LEFT);
            relleno.setColor(LINEA);
            c.drawRect(MARGEN, y + 8, ANCHO - MARGEN, y + 9, relleno);
            y += 24;
        }

        // Totales
        y += 12;
        y = filaTotal(c, texto, context.getString(R.string.estado_cuenta_total_compras),
                DetallePedido.moneda(d.totalCompras), TEXTO, y);
        y = filaTotal(c, texto, context.getString(R.string.estado_cuenta_total_abonado),
                DetallePedido.moneda(d.totalAbonado), TEXTO, y);
        relleno.setColor(DORADO);
        c.drawRect(ANCHO - MARGEN - 240, y - 8, ANCHO - MARGEN, y - 6, relleno);
        y += 10;
        estilo(texto, 13, TEXTO, true);
        c.drawText(context.getString(R.string.estado_cuenta_saldo_total), ANCHO - MARGEN - 240, y, texto);
        estilo(texto, 13, ROJO, true);
        texto.setTextAlign(Paint.Align.RIGHT);
        c.drawText(DetallePedido.moneda(d.saldoPendiente), ANCHO - MARGEN, y, texto);
        texto.setTextAlign(Paint.Align.LEFT);

        estilo(texto, 9, GRIS, false);
        c.drawText(context.getString(R.string.estado_cuenta_pie), MARGEN, ALTO - 24, texto);
        doc.finishPage(pagina);
    }

    private static float encabezadoTabla(Context context, Canvas c, Paint texto, Paint relleno, float[] x, float y) {
        estilo(texto, 9, GRIS, true);
        c.drawText(context.getString(R.string.estado_cuenta_col_fecha), x[0], y, texto);
        c.drawText(context.getString(R.string.estado_cuenta_col_pedido), x[1], y, texto);
        texto.setTextAlign(Paint.Align.RIGHT);
        c.drawText(context.getString(R.string.estado_cuenta_col_total), x[2], y, texto);
        c.drawText(context.getString(R.string.estado_cuenta_col_abonado), x[3], y, texto);
        c.drawText(context.getString(R.string.estado_cuenta_col_saldo), x[4], y, texto);
        texto.setTextAlign(Paint.Align.LEFT);
        relleno.setColor(MARINO);
        c.drawRect(MARGEN, y + 7, ANCHO - MARGEN, y + 8.5f, relleno);
        return y + 26;
    }

    private static float filaTotal(Canvas c, Paint texto, String etiqueta, String valor, int color, float y) {
        estilo(texto, 10, GRIS, false);
        c.drawText(etiqueta, ANCHO - MARGEN - 240, y, texto);
        estilo(texto, 10, color, false);
        texto.setTextAlign(Paint.Align.RIGHT);
        c.drawText(valor, ANCHO - MARGEN, y, texto);
        texto.setTextAlign(Paint.Align.LEFT);
        return y + 18;
    }

    private static String recortar(Paint paint, String texto, float ancho) {
        if (paint.measureText(texto) <= ancho) return texto;
        String s = texto;
        while (s.length() > 1 && paint.measureText(s + "…") > ancho) {
            s = s.substring(0, s.length() - 1);
        }
        return s + "…";
    }

    private static void estilo(Paint p, float tam, int color, boolean negrita) {
        p.setTextSize(tam);
        p.setColor(color);
        p.setTypeface(Typeface.create(Typeface.SANS_SERIF, negrita ? Typeface.BOLD : Typeface.NORMAL));
    }
}

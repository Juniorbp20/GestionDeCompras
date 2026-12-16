package com.example.gestiondecompras.utils;

import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import androidx.annotation.NonNull;

import com.example.gestiondecompras.R;
import com.example.gestiondecompras.models.Pedido;

import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Estado de cuenta del cliente como imagen (mismo estilo que el resumen del pedido): cada pedido
 * con saldo, lo abonado y el total pendiente. Nunca incluye costo ni ganancia.
 */
public final class EstadoCuentaImagen extends ComprobanteImagen {

    private static final int MAX_PEDIDOS = 15;

    private final EstadoCuenta.Datos d;
    private final SimpleDateFormat sdf = new SimpleDateFormat("dd/MM/yyyy", Locale.getDefault());

    private EstadoCuentaImagen(Context context, EstadoCuenta.Datos datos) {
        super(context);
        this.d = datos;
    }

    /**
     * Genera la imagen en segundo plano y la envía: directamente al chat de WhatsApp del cliente
     * si {@code porWhatsApp} y tiene número, o con el selector de aplicaciones en otro caso.
     */
    public static void compartir(@NonNull Context context, @NonNull EstadoCuenta.Datos datos, boolean porWhatsApp) {
        Context app = context.getApplicationContext();
        Toast.makeText(context, R.string.resumen_imagen_generando, Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            Uri uri;
            try {
                EstadoCuentaImagen e = new EstadoCuentaImagen(app, datos);
                String base = datos.nombreCliente.replaceAll("[^\\p{L}\\p{N}]+", "_");
                uri = guardar(app, e.generar(app.getString(R.string.estado_cuenta_titulo),
                                app.getString(R.string.resumen_imagen_fecha, e.sdf.format(new Date()))),
                        "estado_cuenta_" + base);
            } catch (IOException | RuntimeException ex) {
                uri = null;
            }
            Uri resultado = uri;
            new Handler(Looper.getMainLooper()).post(() -> {
                String asunto = context.getString(R.string.estado_cuenta_titulo_texto, datos.nombreCliente);
                String titulo = context.getString(R.string.estado_cuenta_compartir);
                String numero = ContactoUtils.numeroWhatsApp(datos.telefono);
                if (porWhatsApp && !numero.isEmpty()) {
                    String mensaje = context.getString(R.string.estado_cuenta_mensaje,
                            ResumenImagen.primerNombre(datos.nombreCliente), DetallePedido.moneda(datos.saldoPendiente));
                    enviarPorWhatsApp(context, resultado, numero, mensaje, asunto, titulo);
                } else {
                    abrirSelector(context, resultado, asunto, titulo);
                }
            });
        }, "EstadoCuentaImagen").start();
    }

    @Override
    float contenido() {
        y = ARRIBA_TARJETA + 40;
        etiqueta(context.getString(R.string.pedido_detalle_cliente));
        y += 58;
        escribir(recortar(d.nombreCliente, 52, negrita), MARGEN, y, 52, TEXTO, negrita);
        y += 52;
        escribir(context.getResources().getQuantityString(R.plurals.estado_cuenta_pedidos_pendientes,
                d.pedidos.size(), d.pedidos.size()), MARGEN, y, 34, GRIS, regular);
        y += 10;
        separador();

        // Un bloque por pedido: fecha y descripción a la izquierda, saldo a la derecha
        int mostrados = 0;
        for (Pedido p : d.pedidos) {
            if (mostrados++ >= MAX_PEDIDOS) {
                y += 50;
                escribir(context.getString(R.string.estado_cuenta_mas_pedidos, d.pedidos.size() - MAX_PEDIDOS),
                        MARGEN, y, 28, GRIS, regular);
                break;
            }
            y += 56;
            String fecha = p.fechaRegistroEpoch != null && p.fechaRegistroEpoch > 0 ? sdf.format(new Date(p.fechaRegistroEpoch)) : "—";
            String desc = DetallePedido.tiendaYArticulo(p);
            String linea = desc.isEmpty() ? fecha : fecha + " · " + desc;
            escribir(recortarA(linea, 32, semibold, ANCHO - 2 * MARGEN - 300), MARGEN, y, 32, TEXTO, semibold);
            escribirDerecha(DetallePedido.moneda(p.getSaldo()), ANCHO - MARGEN, y, 32, ROJO, negrita);
            y += 42;
            escribir(context.getString(R.string.estado_cuenta_linea_corta,
                            DetallePedido.moneda(p.getTotalGeneral()), DetallePedido.moneda(p.getTotalAbonado())),
                    MARGEN, y, 27, GRIS, regular);
            y += 6;
        }
        separador();

        fila(context.getString(R.string.estado_cuenta_total_compras), DetallePedido.moneda(d.totalCompras), TEXTO);
        fila(context.getString(R.string.estado_cuenta_total_abonado), DetallePedido.moneda(d.totalAbonado), VERDE);

        boolean alDia = !Dinero.esPositivo(d.saldoPendiente);
        return cajaSaldo(context.getString(alDia ? R.string.estado_cuenta_imagen_al_dia : R.string.estado_cuenta_saldo_total),
                DetallePedido.moneda(d.saldoPendiente), alDia);
    }
}

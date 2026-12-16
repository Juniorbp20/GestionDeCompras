package com.example.gestiondecompras.viewmodels;

import com.example.gestiondecompras.servicios.PedidosServicio;
import com.example.gestiondecompras.utils.Dinero;
import android.app.Application;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.example.gestiondecompras.database.AppDatabase;
import com.example.gestiondecompras.models.Abono;
import com.example.gestiondecompras.models.Cliente;
import com.example.gestiondecompras.models.Pedido;
import com.example.gestiondecompras.models.Tarjeta;
import com.example.gestiondecompras.models.Tienda;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class NuevoPedidoViewModel extends AndroidViewModel {

    private final AppDatabase db;
    private final ExecutorService executorService;
    private static final List<String> DEFAULT_TIENDAS = Arrays.asList(
            "Temu",
            "Shein",
            "Amazon",
            "Ebay",
            "AliExpress",
            "Alibaba"
    );

    private final MutableLiveData<List<Cliente>> clientes = new MutableLiveData<>();
    private final MutableLiveData<List<Tienda>> tiendas = new MutableLiveData<>();
    private final MutableLiveData<List<Tarjeta>> tarjetas = new MutableLiveData<>();

    public NuevoPedidoViewModel(@NonNull Application application) {
        super(application);
        db = AppDatabase.getInstance(application);
        executorService = Executors.newSingleThreadExecutor();
        loadInitialData();
    }

    public LiveData<List<Cliente>> getClientes() {
        return clientes;
    }

    public LiveData<List<Tienda>> getTiendas() {
        return tiendas;
    }

    public LiveData<List<Tarjeta>> getTarjetas() {
        return tarjetas;
    }

    public void loadInitialData() {
        executorService.execute(() -> {
            clientes.postValue(db.clienteDao().getAllClientes());

            List<Tienda> tiendasActuales = new ArrayList<>(db.tiendaDao().getAllTiendas());
            if (tiendasActuales.isEmpty()) {
                for (String nombre : DEFAULT_TIENDAS) {
                    Tienda tienda = new Tienda();
                    tienda.setNombre(nombre);
                    db.tiendaDao().insert(tienda);
                }
                tiendasActuales = db.tiendaDao().getAllTiendas();
            }
            tiendas.postValue(tiendasActuales);

            tarjetas.postValue(db.tarjetaDao().getAllTarjetas());
        });
    }

    /** Recarga clientes y tarjetas (al volver de crear uno nuevo). */
    public void recargarListas() {
        executorService.execute(() -> {
            clientes.postValue(db.clienteDao().getAllClientes());
            tarjetas.postValue(db.tarjetaDao().getAllTarjetas());
        });
    }

    /**
     * Crea una tienda (o reutiliza la existente con el mismo nombre, sin distinguir mayúsculas),
     * recarga la lista y devuelve la tienda por {@code resultado}.
     */
    public void crearTienda(String nombre, MutableLiveData<Tienda> resultado) {
        executorService.execute(() -> {
            Tienda existente = db.tiendaDao().buscarPorNombre(nombre);
            if (existente == null) {
                Tienda nueva = new Tienda();
                nueva.setNombre(nombre.trim());
                nueva.id = db.tiendaDao().insert(nueva);
                existente = nueva;
            }
            tiendas.postValue(db.tiendaDao().getAllTiendas());
            resultado.postValue(existente);
        });
    }

    public void savePedido(Pedido pedido, Tarjeta tarjeta, double abonoInicial, String metodoAbono) {
        // La deuda de la tarjeta se recalcula dentro del servicio a partir de la base de datos
        executorService.execute(() -> {
            // El abono inicial entra en la cuenta de Finanzas de su método: que existan las cuentas base
            com.example.gestiondecompras.servicios.FinanzasServicio.asegurarCuentasBase(getApplication(), db);
            new PedidosServicio(db).guardarPedido(pedido, abonoInicial, metodoAbono);
            com.example.gestiondecompras.widgets.ResumenWidget.actualizar(getApplication());
        });
    }

    public LiveData<Pedido> getPedido(long id) {
        MutableLiveData<Pedido> pedidoLiveData = new MutableLiveData<>();
        executorService.execute(() -> {
            Pedido p = db.pedidoDao().getPedidoById(id);
            if (p != null) {
                p.totalAbonado = db.abonoDao().getTotalAbonado(id);
            }
            pedidoLiveData.postValue(p);
        });
        return pedidoLiveData;
    }

    @Override
    protected void onCleared() {
        super.onCleared();
        executorService.shutdown();
    }
}

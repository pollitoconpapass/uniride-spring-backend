package com.uniride.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.uniride.dto.requests.SolicitudRequest;
import com.uniride.entities.Ruta;
import com.uniride.entities.Solicitud;
import com.uniride.entities.Usuario;
import com.uniride.entities.Viaje;
import com.uniride.enums.EstadoRuta;
import com.uniride.enums.EstadoAcuerdo;
import com.uniride.enums.EstadoSolicitud;
import com.uniride.enums.EstadoViaje;
import com.uniride.enums.Rol;
import com.uniride.enums.TipoCompensacion;
import com.uniride.enums.TipoNotificacion;
import com.uniride.exceptions.BusinessException;
import com.uniride.repositories.RutaRepository;
import com.uniride.repositories.AcuerdoCompensacionRepository;
import com.uniride.repositories.SolicitudRepository;
import com.uniride.repositories.UsuarioRepository;
import com.uniride.repositories.ViajeRepository;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/** Requiere transacciones reales (H2) y dos hilos, no solo Mockito. */
@SpringBootTest
class CancelacionAceptacionConcurrencia113IntegrationTest {
    @Autowired SolicitudService solicitudService;
    @Autowired ViajeService viajeService;
    @Autowired UsuarioRepository usuarios;
    @Autowired RutaRepository rutas;
    @Autowired ViajeRepository viajes;
    @Autowired SolicitudRepository solicitudes;
    @Autowired AcuerdoCompensacionRepository acuerdos;
    @Autowired PerfilRolService roles;
    @MockitoBean UsuarioService usuarioService;
    @MockitoBean NotificacionService notificaciones;

    private static final AtomicLong TEL = new AtomicLong(960000000L);

    private Usuario usuario(Rol rol) {
        String unico = UUID.randomUUID().toString().replace("-", "");
        var creado = usuarios.save(Usuario.builder()
                .correoInstitucional(unico + "@upc.edu.pe")
                .contrasenaHash("$2a$10$abcdefghijklmnopqrstuv")
                .nombre("Prueba").apellidos("Integracion")
                .telefono(Long.toString(TEL.incrementAndGet()))
                .rolPrincipal(rol).aceptaTerminos(true).build());
        roles.asegurarPerfil(creado, rol);
        return creado;
    }

    private Viaje crearViaje(Usuario conductor) {
        Ruta ruta = rutas.save(Ruta.builder().conductor(conductor)
                .origen("Surco").destino("UPC").puntosReferencia("Primavera")
                .capacidadMaxima(2).estado(EstadoRuta.ACTIVA).build());
        return viajes.save(Viaje.builder().ruta(ruta).fecha(LocalDate.now().plusDays(3))
                .hora(LocalTime.of(9, 0)).dia("Lunes")
                .estado(EstadoViaje.PROGRAMADO).build());
    }

    @Test
    void cancelarYAceptarSimultaneamenteNoDejaPasajerosAceptadosEnViajeCancelado() throws Exception {
        Usuario conductor = usuario(Rol.CONDUCTOR);
        Viaje viaje = crearViaje(conductor);
        Solicitud solicitud = solicitudes.save(Solicitud.builder()
                .viaje(viaje).pasajero(usuario(Rol.PASAJERO))
                .estado(EstadoSolicitud.PENDIENTE)
                .preferenciaCompensacion(TipoCompensacion.DINERO)
                .mensaje("Me interesa").build());
        when(usuarioService.usuarioActual()).thenReturn(conductor);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch salir = new CountDownLatch(1);
        try {
            Future<Boolean> aceptar = pool.submit(() -> {
                salir.await(5, TimeUnit.SECONDS);
                try {
                    solicitudService.aceptar(solicitud.getId());
                    return true;
                } catch (BusinessException e) {
                    return false;
                }
            });
            Future<?> cancelar = pool.submit(() -> {
                salir.await(5, TimeUnit.SECONDS);
                viajeService.cancelar(viaje.getId());
                return null;
            });
            salir.countDown();
            aceptar.get(15, TimeUnit.SECONDS);
            cancelar.get(15, TimeUnit.SECONDS);
            Viaje finalizado = viajes.findById(viaje.getId()).orElseThrow();
            assertThat(finalizado.getEstado()).isEqualTo(EstadoViaje.CANCELADO);
            assertThat(finalizado.getPasajeros()).isZero();
            assertThat(solicitudes.findById(solicitud.getId()).orElseThrow().getEstado())
                    .isEqualTo(EstadoSolicitud.CANCELADA);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void dosSolicitudesSimultaneasDelMismoPasajeroNoSeDuplican() throws Exception {
        Usuario conductor = usuario(Rol.CONDUCTOR);
        Usuario pasajero = usuario(Rol.PASAJERO);
        Viaje viaje = crearViaje(conductor);
        when(usuarioService.usuarioActual()).thenReturn(pasajero);
        SolicitudRequest request = new SolicitudRequest("Viaje a la UPC", TipoCompensacion.DINERO, null);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch salir = new CountDownLatch(1);
        try {
            java.util.concurrent.Callable<Boolean> trabajo = () -> {
                salir.await(5, TimeUnit.SECONDS);
                try {
                    solicitudService.crear(viaje.getId(), request);
                    return true;
                } catch (BusinessException e) {
                    return false;
                }
            };
            Future<Boolean> a = pool.submit(trabajo);
            Future<Boolean> b = pool.submit(trabajo);
            salir.countDown();
            assertThat((a.get(15, TimeUnit.SECONDS) ? 1 : 0)
                    + (b.get(15, TimeUnit.SECONDS) ? 1 : 0)).isEqualTo(1);
            List<Solicitud> guardadas = solicitudes.findByViajeIdAndEstadoIn(
                    viaje.getId(), List.of(EstadoSolicitud.PENDIENTE));
            assertThat(guardadas).hasSize(1);
            assertThat(guardadas.get(0).getPasajero().getId()).isEqualTo(pasajero.getId());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void dosRetirosDelMismoPasajeroLiberanUnSoloCupo() throws Exception {
        var conductor = usuario(Rol.CONDUCTOR);
        var pasajero = usuario(Rol.PASAJERO);
        var viaje = crearViaje(conductor);
        var solicitud = pendiente(viaje, pasajero);
        aceptar(conductor, solicitud);

        concurrentes(pasajero, () -> retirarSiEsPosible(solicitud), pasajero, () -> retirarSiEsPosible(solicitud));

        assertThat(viajes.findById(viaje.getId()).orElseThrow().getPasajeros()).isZero();
        assertThat(estado(solicitud)).isEqualTo(EstadoSolicitud.CANCELADA);
        verify(notificaciones, times(1)).notificar(argThat(u -> conductor.getId().equals(u.getId())), eq(TipoNotificacion.EXITO),
                eq("Solicitud cancelada"), contains("Se liberó un cupo"));
    }

    @Test
    void dosPasajerosPuedenRetirarseSinPerderUnaActualizacionDelContador() throws Exception {
        var conductor = usuario(Rol.CONDUCTOR);
        var primero = usuario(Rol.PASAJERO);
        var segundo = usuario(Rol.PASAJERO);
        var viaje = crearViaje(conductor);
        var a = pendiente(viaje, primero);
        var b = pendiente(viaje, segundo);
        aceptar(conductor, a);
        aceptar(conductor, b);

        concurrentes(primero, () -> solicitudService.cancelar(a.getId()),
                segundo, () -> solicitudService.cancelar(b.getId()));

        assertThat(viajes.findById(viaje.getId()).orElseThrow().getPasajeros()).isZero();
        assertThat(estado(a)).isEqualTo(EstadoSolicitud.CANCELADA);
        assertThat(estado(b)).isEqualTo(EstadoSolicitud.CANCELADA);
    }

    @Test
    void aceptarMientrasOtroPasajeroSeRetiraMantieneElContador() throws Exception {
        var conductor = usuario(Rol.CONDUCTOR);
        var pasajero = usuario(Rol.PASAJERO);
        var viaje = crearViaje(conductor);
        var aceptada = pendiente(viaje, pasajero);
        var pendiente = pendiente(viaje, usuario(Rol.PASAJERO));
        aceptar(conductor, aceptada);

        concurrentes(pasajero, () -> solicitudService.cancelar(aceptada.getId()),
                conductor, () -> solicitudService.aceptar(pendiente.getId()));

        assertThat(viajes.findById(viaje.getId()).orElseThrow().getPasajeros()).isEqualTo(1);
        assertThat(estado(aceptada)).isEqualTo(EstadoSolicitud.CANCELADA);
        assertThat(estado(pendiente)).isEqualTo(EstadoSolicitud.ACEPTADA);
    }

    @Test
    void retiroConcurrenteConCancelacionGlobalConservaUnSoloResultadoPorSolicitud() throws Exception {
        var conductor = usuario(Rol.CONDUCTOR);
        var pasajero = usuario(Rol.PASAJERO);
        var viaje = crearViaje(conductor);
        var aceptada = pendiente(viaje, pasajero);
        var otra = pendiente(viaje, usuario(Rol.PASAJERO));
        aceptar(conductor, aceptada);
        aceptar(conductor, otra);

        concurrentes(pasajero, () -> retirarSiEsPosible(aceptada), conductor, () -> viajeService.cancelar(viaje.getId()));

        var finalizado = viajes.findById(viaje.getId()).orElseThrow();
        assertThat(finalizado.getEstado()).isEqualTo(EstadoViaje.CANCELADO);
        assertThat(finalizado.getPasajeros()).isZero();
        assertThat(estado(aceptada)).isEqualTo(EstadoSolicitud.CANCELADA);
        assertThat(estado(otra)).isEqualTo(EstadoSolicitud.CANCELADA);
    }

    @Test
    void inicioConcurrenteConRetiroRespetaLaHoraDeSalida() throws Exception {
        var conductor = usuario(Rol.CONDUCTOR);
        var pasajero = usuario(Rol.PASAJERO);
        var viaje = crearViaje(conductor);
        var aceptada = pendiente(viaje, pasajero);
        aceptar(conductor, aceptada);
        var salida = LocalDateTime.now(com.uniride.config.TiempoConfig.LIMA).minusMinutes(2);
        viaje = viajes.findById(viaje.getId()).orElseThrow();
        viaje.setFecha(salida.toLocalDate());
        viaje.setHora(salida.toLocalTime());
        viaje.setConfirmado(true);
        Long id = viajes.save(viaje).getId();

        concurrentes(pasajero, () -> retirarSiEsPosible(aceptada), conductor, () -> viajeService.iniciar(id));

        assertThat(viajes.findById(id).orElseThrow().getEstado()).isEqualTo(EstadoViaje.EN_PROGRESO);
        assertThat(viajes.findById(id).orElseThrow().getPasajeros()).isEqualTo(1);
        assertThat(estado(aceptada)).isEqualTo(EstadoSolicitud.ACEPTADA);
    }

    @Test
    void unFalloAlNotificarRevierteElCupoLaSolicitudYElAcuerdo() {
        var conductor = usuario(Rol.CONDUCTOR);
        var pasajero = usuario(Rol.PASAJERO);
        var viaje = crearViaje(conductor);
        var aceptada = pendiente(viaje, pasajero);
        aceptar(conductor, aceptada);
        when(usuarioService.usuarioActual()).thenReturn(pasajero);
        when(notificaciones.notificar(argThat(u -> conductor.getId().equals(u.getId())),
                eq(TipoNotificacion.EXITO), eq("Solicitud cancelada"), anyString()))
                .thenThrow(new IllegalStateException("Fallo de persistencia de prueba"));

        assertThatThrownBy(() -> solicitudService.cancelar(aceptada.getId())).isInstanceOf(IllegalStateException.class);
        assertThat(viajes.findById(viaje.getId()).orElseThrow().getPasajeros()).isEqualTo(1);
        assertThat(estado(aceptada)).isEqualTo(EstadoSolicitud.ACEPTADA);
        assertThat(acuerdos.findBySolicitudId(aceptada.getId()).orElseThrow().getEstado()).isEqualTo(EstadoAcuerdo.BORRADOR);
    }

    private Solicitud pendiente(Viaje viaje, Usuario pasajero) {
        return solicitudes.save(Solicitud.builder().viaje(viaje).pasajero(pasajero)
                .estado(EstadoSolicitud.PENDIENTE).preferenciaCompensacion(TipoCompensacion.DINERO).build());
    }

    private void aceptar(Usuario conductor, Solicitud solicitud) {
        when(usuarioService.usuarioActual()).thenReturn(conductor);
        solicitudService.aceptar(solicitud.getId());
    }

    private EstadoSolicitud estado(Solicitud solicitud) {
        return solicitudes.findById(solicitud.getId()).orElseThrow().getEstado();
    }

    private void retirarSiEsPosible(Solicitud solicitud) {
        try {
            solicitudService.cancelar(solicitud.getId());
        } catch (BusinessException conflicto) {
            assertThat(conflicto.getMessage()).containsAnyOf("ya fue cancelada", "ya ocurrió", "no está activo");
        }
    }

    private void concurrentes(Usuario primero, Runnable operacionA, Usuario segundo, Runnable operacionB) throws Exception {
        ThreadLocal<Usuario> actor = new ThreadLocal<>();
        when(usuarioService.usuarioActual()).thenAnswer(ignorado -> actor.get());
        CountDownLatch inicio = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            var a = pool.submit(() -> ejecutar(primero, operacionA, actor, inicio));
            var b = pool.submit(() -> ejecutar(segundo, operacionB, actor, inicio));
            inicio.countDown();
            a.get(15, TimeUnit.SECONDS);
            b.get(15, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }
    }

    private Void ejecutar(Usuario usuario, Runnable operacion, ThreadLocal<Usuario> actor, CountDownLatch inicio)
            throws InterruptedException {
        actor.set(usuario);
        try {
            if (!inicio.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("Tiempo de espera agotado");
            operacion.run();
            return null;
        } finally {
            actor.remove();
        }
    }
}

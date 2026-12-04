package com.uniride.services;

import com.uniride.dto.requests.RechazarMultipleRequest;
import com.uniride.dto.requests.RechazarRequest;
import com.uniride.dto.requests.SolicitudRequest;
import com.uniride.dto.responses.SolicitudRespuesta;
import com.uniride.dto.responses.PenalidadHistorialRespuesta;
import com.uniride.dto.responses.SolicitudHistorialRespuesta;
import com.uniride.dto.responses.SolicitudesHistorialResumenRespuesta;
import com.uniride.entities.AcuerdoCompensacion;
import com.uniride.entities.MetodoCompensacion;
import com.uniride.entities.Penalidad;
import com.uniride.entities.Perfil;
import com.uniride.entities.Solicitud;
import com.uniride.entities.Usuario;
import com.uniride.entities.Viaje;
import com.uniride.enums.EstadoAcuerdo;
import com.uniride.enums.Rol;
import com.uniride.exceptions.NoPermitidoException;
import com.uniride.enums.EstadoRuta;
import com.uniride.enums.EstadoSolicitud;
import com.uniride.enums.EstadoViaje;
import com.uniride.enums.TipoNotificacion;
import com.uniride.exceptions.BusinessException;
import com.uniride.exceptions.CamposInvalidosException;
import com.uniride.exceptions.ResourceNotFoundException;
import com.uniride.mappers.SolicitudMapper;
import com.uniride.repositories.AcuerdoCompensacionRepository;
import com.uniride.repositories.MetodoCompensacionRepository;
import com.uniride.repositories.PerfilRepository;
import com.uniride.repositories.PenalidadRepository;
import com.uniride.repositories.SolicitudRepository;
import com.uniride.repositories.ViajeRepository;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.HashMap;
import java.util.stream.Collectors;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SolicitudService {

    @org.springframework.beans.factory.annotation.Autowired
    private java.time.Clock clock = java.time.Clock.system(com.uniride.config.TiempoConfig.LIMA);

    public static final List<EstadoSolicitud> ESTADOS_CANCELABLES =
            List.of(EstadoSolicitud.PENDIENTE, EstadoSolicitud.ACEPTADA);
    private static final List<EstadoSolicitud> ESTADOS_BLOQUEANTES =
            List.of(EstadoSolicitud.PENDIENTE, EstadoSolicitud.ACEPTADA);

    private final SolicitudRepository solicitudRepository;
    private final PenalidadRepository penalidadRepository;
    private final ViajeRepository viajeRepository;
    private final PerfilRepository perfilRepository;
    private final AcuerdoCompensacionRepository acuerdoCompensacionRepository;
    private final MetodoCompensacionRepository metodoCompensacionRepository;
    private final SolicitudMapper solicitudMapper;
    private final UsuarioService usuarioService;
    private final NotificacionService notificacionService;

    public SolicitudService(SolicitudRepository solicitudRepository, ViajeRepository viajeRepository,
            PerfilRepository perfilRepository, AcuerdoCompensacionRepository acuerdoCompensacionRepository,
            MetodoCompensacionRepository metodoCompensacionRepository,
            SolicitudMapper solicitudMapper, UsuarioService usuarioService,
            NotificacionService notificacionService, PenalidadRepository penalidadRepository) {
        this.solicitudRepository = solicitudRepository;
        this.penalidadRepository = penalidadRepository;
        this.viajeRepository = viajeRepository;
        this.perfilRepository = perfilRepository;
        this.acuerdoCompensacionRepository = acuerdoCompensacionRepository;
        this.metodoCompensacionRepository = metodoCompensacionRepository;
        this.solicitudMapper = solicitudMapper;
        this.usuarioService = usuarioService;
        this.notificacionService = notificacionService;
    }

    @Transactional
    public SolicitudRespuesta crear(Long viajeId, SolicitudRequest request) {
        Usuario pasajero = usuarioService.usuarioActual();
        // 11.3: serializar con aceptar/cancelar/eliminar/iniciar un viaje.
        // Evita dos solicitudes pendientes duplicadas simultaneas.
        Viaje viaje = viajeRepository.bloquearParaAceptar(viajeId)
                .orElseThrow(() -> new ResourceNotFoundException("Viaje no encontrado"));

        Usuario conductor = viaje.getRuta().getConductor();
        MetodoCompensacion metodo = validarCreacion(viaje, pasajero, request, true);

        Solicitud solicitud = solicitudMapper.toSolicitud(request);
        solicitud.setViaje(viaje);
        solicitud.setPasajero(pasajero);
        solicitud.setEstado(EstadoSolicitud.PENDIENTE);
        solicitud.setMetodoCompensacion(metodo);
        Solicitud guardada = solicitudRepository.save(solicitud);

        notificacionService.notificar(conductor, TipoNotificacion.EXITO, "Nueva solicitud de viaje",
                pasajero.getNombre() + " solicitó unirse a tu viaje del "
                        + viaje.getDia() + " " + viaje.getFecha() + " a las " + viaje.getHora() + ".");

        return solicitudMapper.toSolicitudRespuesta(guardada,
                advertenciaPreferencia(pasajero, conductor, request), null, null);
    }

    /** Validates the same business rules without notifications, locks or writes. */
    @Transactional(readOnly = true)
    public Viaje validarCreacion(Long viajeId, SolicitudRequest request) {
        Usuario pasajero = usuarioService.usuarioActual();
        Viaje viaje = viajeRepository.findById(viajeId)
                .orElseThrow(() -> new ResourceNotFoundException("Viaje no encontrado"));
        validarCreacion(viaje, pasajero, request, false);
        return viaje;
    }

    private MetodoCompensacion validarCreacion(Viaje viaje, Usuario pasajero,
            SolicitudRequest request, boolean notificarDuplicado) {
        Usuario conductor = viaje.getRuta().getConductor();
        if (conductor.getId().equals(pasajero.getId())) {
            throw new BusinessException("No puedes solicitar un viaje de tu propia ruta");
        }
        validarSalidaFutura(viaje);
        if (viaje.getRuta().getEstado() == EstadoRuta.ELIMINADA) {
            throw new BusinessException("No puedes solicitar viajes de una ruta eliminada");
        }
        if (viaje.getEstado() != EstadoViaje.PROGRAMADO) {
            throw new BusinessException(
                    "El viaje ya no acepta solicitudes; estado actual: " + viaje.getEstado());
        }
        if (solicitudRepository.existsByViajeIdAndPasajeroIdAndEstadoIn(
                viaje.getId(), pasajero.getId(), ESTADOS_BLOQUEANTES)) {
            if (notificarDuplicado) notificacionService.notificarAccionYaRealizada(pasajero,
                    "Solicitud ya registrada",
                    "Ya habias enviado una solicitud para el viaje del "
                            + viaje.getFecha() + " a las " + viaje.getHora()
                            + ". No se creo una solicitud duplicada.");
            throw new BusinessException("Ya enviaste una solicitud para este viaje");
        }

        if (viaje.getPasajeros() >= viaje.getRuta().getCapacidadMaxima()) {
            throw new BusinessException("La ruta ya no tiene cupos disponibles");
        }

        return validarMetodoCompensacion(request, pasajero);
    }

    @Transactional(readOnly = true)
    public Page<SolicitudRespuesta> listarMisSolicitudes(EstadoSolicitud estado, int page, int size) {
        validarPaginacion(page, size);
        Usuario pasajero = usuarioService.usuarioActual();
        PageRequest pageable = PageRequest.of(page, size, Sort.by("fechaCreacion").descending());

        Page<Solicitud> solicitudes = estado == null
                ? solicitudRepository.findByPasajeroId(pasajero.getId(), pageable)
                : solicitudRepository.buscarPorPasajeroYEstado(pasajero.getId(), estado, pageable);

        return solicitudes.map(solicitudMapper::toSolicitudRespuesta);
    }

    /**
     * US13: historial solo lectura de solicitudes propias, incluyendo viajes pasados,
     * cancelados, completados o vencidos, ademas de solicitudes rechazadas/canceladas.
     * No modifica las solicitudes ni muestra penalidades del conductor u otros usuarios.
     */
    @Transactional(readOnly = true)
    public SolicitudesHistorialResumenRespuesta historialMisSolicitudes(int page, int size) {
        validarPaginacion(page, size);
        Usuario pasajero = usuarioService.usuarioActual();
        LocalDateTime ahora = LocalDateTime.now(clock);
        Page<Solicitud> pagina = solicitudRepository.buscarHistorialUS13(
                pasajero.getId(), ahora.toLocalDate(), ahora.toLocalTime(),
                List.of(EstadoViaje.CANCELADO, EstadoViaje.COMPLETADO, EstadoViaje.VENCIDO),
                List.of(EstadoSolicitud.RECHAZADA, EstadoSolicitud.CANCELADA),
                PageRequest.of(page, size));

        // Cargar penalidades por usuario y por los viajes presentes en la pagina.
        // Evitar N+1, evitar consultar con lista IN vacia y evitar filtrar por viaje solamente.
        List<Long> idsViaje = pagina.getContent().stream()
                .map(s -> s.getViaje().getId())
                .distinct().toList();
        Map<Long, List<PenalidadHistorialRespuesta>> penalidadesPorViaje = new HashMap<>();
        if (!idsViaje.isEmpty()) {
            List<Penalidad> penalidades = penalidadRepository.findByUsuarioIdAndViajeIdIn(
                    pasajero.getId(), idsViaje);
            penalidadesPorViaje = penalidades.stream().collect(Collectors.groupingBy(
                    p -> p.getViaje().getId(),
                    Collectors.mapping(
                            p -> new PenalidadHistorialRespuesta(
                                    p.getId(), p.getTipo(), p.getMotivo(), p.getFecha()),
                            Collectors.toList())));
        }
        Map<Long, List<PenalidadHistorialRespuesta>> porViaje = penalidadesPorViaje;
        Page<SolicitudHistorialRespuesta> resultado = pagina.map(s ->
                new SolicitudHistorialRespuesta(
                        solicitudMapper.toSolicitudRespuesta(s),
                        s.getViaje().getEstado(),
                        true,
                        List.copyOf(porViaje.getOrDefault(s.getViaje().getId(), List.of()))));
        String mensaje = null;
        if (resultado.isEmpty()) {
            mensaje = resultado.getTotalElements() > 0
                    ? "No hay solicitudes historicas en esta pagina. Prueba una pagina anterior."
                    : "Aun no tienes solicitudes en tu historial.";
        }
        return new SolicitudesHistorialResumenRespuesta(resultado, mensaje);
    }

    private void validarPaginacion(int page, int size) {
        if (page < 0 || size < 1 || size > 100) {
            throw new CamposInvalidosException(
                    "La pagina debe ser >= 0 y el tamaño debe estar entre 1 y 100");
        }
    }

    @Transactional
    public SolicitudRespuesta cancelar(Long id) {
        return cancelar(id, null);
    }

    @Transactional
    public SolicitudRespuesta cancelar(Long id, EstadoSolicitud estadoEsperado) {
        Usuario pasajero = pasajeroParaCancelar();
        Long viajeId = solicitudRepository.buscarViajeIdParaCancelar(id, pasajero.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Solicitud no encontrada"));
        Viaje viaje = viajeRepository.bloquearParaAceptar(viajeId)
                .orElseThrow(() -> new ResourceNotFoundException("Viaje no encontrado"));
        Solicitud solicitud = solicitudRepository.findByIdAndPasajeroId(id, pasajero.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Solicitud no encontrada"));
        validarCancelacion(solicitud, estadoEsperado);
        boolean liberaCupo = solicitud.getEstado() == EstadoSolicitud.ACEPTADA;
        if (liberaCupo) {
            viaje.setPasajeros(viaje.getPasajeros() - 1);
            acuerdoCompensacionRepository.findBySolicitudId(id)
                    .ifPresent(acuerdo -> acuerdo.setEstado(EstadoAcuerdo.RECHAZADO));
        }
        solicitud.setEstado(EstadoSolicitud.CANCELADA);
        Solicitud cancelada = solicitudRepository.save(solicitud);

        notificacionService.notificar(viaje.getRuta().getConductor(), TipoNotificacion.EXITO, "Solicitud cancelada",
                pasajero.getNombre() + (liberaCupo ? " canceló su participación en tu viaje del " : " canceló su solicitud a tu viaje del ")
                        + viaje.getDia() + " " + viaje.getFecha() + "."
                        + (liberaCupo ? " Se liberó un cupo y el viaje continúa programado." : ""));

        return solicitudMapper.toSolicitudRespuesta(cancelada);
    }

    @Transactional(readOnly = true)
    public void validarCancelacion(Long id, EstadoSolicitud estadoEsperado) {
        Usuario pasajero = pasajeroParaCancelar();
        validarCancelacion(solicitudRepository.findByIdAndPasajeroId(id, pasajero.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Solicitud no encontrada")), estadoEsperado);
    }

    private Usuario pasajeroParaCancelar() {
        Usuario pasajero = usuarioService.usuarioActual();
        if (pasajero.getRolPrincipal() != Rol.PASAJERO)
            throw new NoPermitidoException("Solo un pasajero puede cancelar sus solicitudes");
        return pasajero;
    }

    private void validarCancelacion(Solicitud solicitud, EstadoSolicitud estadoEsperado) {
        EstadoSolicitud estado = solicitud.getEstado();
        if (!ESTADOS_CANCELABLES.contains(estado)) {
            throw new BusinessException(estado == EstadoSolicitud.CANCELADA
                    ? "Tu solicitud ya fue cancelada" : "La solicitud ya no se puede cancelar. Estado actual: " + estado);
        }
        if (estadoEsperado != null && estadoEsperado != estado) {
            throw new BusinessException("Cambió el estado de la solicitud. Solicita una nueva propuesta de cancelación.");
        }
        if (solicitud.getViaje().getEstado() != EstadoViaje.PROGRAMADO) {
            throw new BusinessException(
                    "El viaje ya no está activo; estado actual: "
                            + solicitud.getViaje().getEstado());
        }
        validarSalidaFutura(solicitud.getViaje());
        if (estado == EstadoSolicitud.ACEPTADA && solicitud.getViaje().getPasajeros() <= 0) {
            throw new BusinessException("La solicitud está aceptada pero el viaje no registra cupos ocupados.");
        }
    }

    @Transactional(readOnly = true)
    public Page<SolicitudRespuesta> listarRecibidas(Long viajeId, EstadoSolicitud estado,
            int page, int size) {
        validarPaginacion(page, size);
        Usuario conductor = usuarioService.usuarioActual();
        viajeRepository.findByIdAndRutaConductorId(viajeId, conductor.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Viaje no encontrado"));

        PageRequest pageable = PageRequest.of(page, size, Sort.by("fechaCreacion").descending());
        Page<Solicitud> solicitudes = estado == null
                ? solicitudRepository.findByViajeIdOrderByFechaCreacionDesc(viajeId, pageable)
                : solicitudRepository.buscarPorViajeYEstado(viajeId, estado, pageable);

        List<Long> idsPasajero = solicitudes.getContent().stream()
                .map(s -> s.getPasajero().getId()).distinct().toList();
        var perfiles = idsPasajero.isEmpty() ? Map.<Long,Perfil>of()
                : perfilRepository.findByUsuarioIdIn(idsPasajero).stream().collect(
                        Collectors.toMap(p -> p.getUsuario().getId(), p -> p));

        return solicitudes.map(solicitud -> {
            Perfil perfil = perfiles.get(solicitud.getPasajero().getId());
            return solicitudMapper.toSolicitudRespuesta(solicitud, null,
                    perfil == null ? null : perfil.getCarrera(),
                    perfil == null ? null : perfil.getDistrito());
        });
    }

    @Transactional
    public SolicitudRespuesta aceptar(Long id) {
        Usuario conductor = usuarioService.usuarioActual();

        // 11.2: consultar inicialmente solo el ID del viaje, NO la entidad completa.
        // Si se carga Viaje antes del lock, el contexto JPA podría conservar un
        // contador de pasajeros obsoleto mientras otra aceptación está en curso.
        Long viajeId = solicitudRepository.buscarViajeIdParaAceptar(id, conductor.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Solicitud no encontrada"));
        Viaje viaje = viajeRepository.bloquearParaAceptar(viajeId)
                .orElseThrow(() -> new ResourceNotFoundException("Viaje no encontrado"));

        // Releer la solicitud después de adquirir el bloqueo. Esto impide que
        // dos peticiones que aceptan el mismo ID creen acuerdos/cupos duplicados.
        Solicitud solicitud = solicitudRepository.findByIdAndViajeRutaConductorId(id, conductor.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Solicitud no encontrada"));
        if (solicitud.getEstado() == EstadoSolicitud.ACEPTADA) {
            notificacionService.notificarAccionYaRealizada(conductor,
                    "Solicitud ya aceptada",
                    "La solicitud " + id + " ya estaba aceptada. No se duplicaron los cupos ni el acuerdo.");
        }
        validarSolicitudProcesable(solicitud);

        // Al estar dentro del mismo @Transactional, el bloqueo y el incremento
        // se liberan juntos al commit. La siguiente solicitud lee el cupo nuevo.
        validarCupo(viaje);

        solicitud.setEstado(EstadoSolicitud.ACEPTADA);
        Solicitud aceptada = solicitudRepository.save(solicitud);

        viaje.setPasajeros(viaje.getPasajeros() + 1);
        viajeRepository.save(viaje);

        AcuerdoCompensacion acuerdo = AcuerdoCompensacion.builder()
                .solicitud(aceptada)
                .terminos(terminosAcuerdo(aceptada))
                .estado(EstadoAcuerdo.BORRADOR)
                .build();
        acuerdoCompensacionRepository.save(acuerdo);
        aceptada.setAcuerdo(acuerdo);

        notificacionService.notificar(solicitud.getPasajero(), TipoNotificacion.EXITO,
                "Solicitud aceptada",
                conductor.getNombre() + " aceptó tu solicitud para el viaje del "
                        + viaje.getDia() + " " + viaje.getFecha() + " a las " + viaje.getHora()
                        + ". Se generó un borrador de acuerdo de compensación ("
                        + solicitud.getPreferenciaCompensacion() + ").");

        return solicitudMapper.toSolicitudRespuesta(aceptada);
    }

    @Transactional(readOnly = true)
    public Long viajeDeSolicitudRecibida(Long id) {
        return solicitudRepository.buscarViajeIdParaAceptar(id, usuarioService.usuarioActual().getId())
                .orElseThrow(() -> new ResourceNotFoundException("Solicitud no encontrada"));
    }

    @Transactional(readOnly = true)
    public Solicitud solicitudRecibida(Long id) {
        return solicitudRepository.findByIdAndViajeRutaConductorId(id, usuarioService.usuarioActual().getId())
                .orElseThrow(() -> new ResourceNotFoundException("Solicitud no encontrada"));
    }

    @Transactional(readOnly = true)
    public List<Solicitud> pendientesRecibidas(Viaje viaje) {
        if (!viaje.getRuta().getConductor().getId().equals(usuarioService.usuarioActual().getId())) {
            throw new ResourceNotFoundException("Viaje no encontrado");
        }
        return solicitudRepository.findByViajeIdAndEstadoIn(viaje.getId(), List.of(EstadoSolicitud.PENDIENTE));
    }

    @Transactional
    public SolicitudRespuesta rechazar(Long id, RechazarRequest request) {
        Usuario conductor = usuarioService.usuarioActual();
        Long viajeId = solicitudRepository.buscarViajeIdParaAceptar(id, conductor.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Solicitud no encontrada"));
        viajeRepository.bloquearParaAceptar(viajeId)
                .orElseThrow(() -> new ResourceNotFoundException("Viaje no encontrado"));
        Solicitud solicitud = solicitudRepository.findByIdAndViajeRutaConductorId(id, conductor.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Solicitud no encontrada"));
        if (solicitud.getEstado() == EstadoSolicitud.RECHAZADA) {
            notificacionService.notificarAccionYaRealizada(conductor,
                    "Solicitud ya rechazada",
                    "La solicitud " + id + " ya estaba rechazada. No se duplico el rechazo.");
        }
        validarSolicitudProcesable(solicitud);

        return rechazarInterna(solicitud, request == null ? null : request.motivo(), conductor);
    }

    @Transactional
    public List<SolicitudRespuesta> rechazarMultiple(RechazarMultipleRequest request) {
        Usuario conductor = usuarioService.usuarioActual();
        List<SolicitudRespuesta> resultados = new ArrayList<>();
        LinkedHashSet<Long> ids = new LinkedHashSet<>(request.ids());
        Map<Long, Long> viajesPorSolicitud = new HashMap<>();
        for (Long id : ids) {
            Long viajeId = solicitudRepository.buscarViajeIdParaAceptar(id, conductor.getId())
                    .orElseThrow(() -> new ResourceNotFoundException("Solicitud no encontrada: " + id));
            viajesPorSolicitud.put(id, viajeId);
        }
        // Orden global evita interbloqueos entre rechazos masivos de viajes distintos.
        for (Long viajeId : viajesPorSolicitud.values().stream().distinct().sorted().toList()) {
            viajeRepository.bloquearParaAceptar(viajeId)
                    .orElseThrow(() -> new ResourceNotFoundException("Viaje no encontrado"));
        }
        for (Long id : ids) {
            Solicitud solicitud = solicitudRepository.findByIdAndViajeRutaConductorId(id, conductor.getId())
                    .orElseThrow(() -> new ResourceNotFoundException("Solicitud no encontrada: " + id));
            validarSolicitudProcesable(solicitud);
            resultados.add(rechazarInterna(solicitud, request.motivo(), conductor));
        }
        return resultados;
    }

    private SolicitudRespuesta rechazarInterna(Solicitud solicitud, String motivo, Usuario conductor) {
        Viaje viaje = solicitud.getViaje();
        solicitud.setEstado(EstadoSolicitud.RECHAZADA);
        solicitud.setMotivoRechazo(normalizarMotivo(motivo));
        Solicitud rechazada = solicitudRepository.save(solicitud);

        String mensaje = conductor.getNombre() + " revisó tu solicitud y la rechazó para el viaje del "
                + viaje.getDia() + " " + viaje.getFecha() + " a las " + viaje.getHora() + "."
                + (rechazada.getMotivoRechazo() != null
                        ? " Motivo: " + rechazada.getMotivoRechazo()
                        : "");
        notificacionService.notificar(solicitud.getPasajero(), TipoNotificacion.ADVERTENCIA,
                "Solicitud rechazada", mensaje);

        return solicitudMapper.toSolicitudRespuesta(rechazada);
    }

    public void validarAceptacion(Solicitud solicitud) {
        validarSolicitudProcesable(solicitud);
        validarCupo(solicitud.getViaje());
    }

    private void validarCupo(Viaje viaje) {
        if (viaje.getPasajeros() >= viaje.getRuta().getCapacidadMaxima()) {
            throw new BusinessException("La ruta ya no tiene cupos disponibles");
        }
    }

    public void validarSolicitudProcesable(Solicitud solicitud) {
        Viaje viaje = solicitud.getViaje();

        if (solicitud.getEstado() != EstadoSolicitud.PENDIENTE) {
            throw new BusinessException(
                    "La solicitud ya fue procesada; estado actual: " + solicitud.getEstado());
        }
        if (viaje.getEstado() != EstadoViaje.PROGRAMADO) {
            throw new BusinessException(
                    "El viaje ya no está activo; estado actual: " + viaje.getEstado());
        }
        validarSalidaFutura(viaje);
    }

    private void validarSalidaFutura(Viaje viaje) {
        LocalDateTime salida = LocalDateTime.of(viaje.getFecha(), viaje.getHora());
        if (!salida.isAfter(LocalDateTime.now(clock))) {
            throw new BusinessException("El viaje ya ocurrió");
        }
    }

    private MetodoCompensacion validarMetodoCompensacion(SolicitudRequest request, Usuario pasajero) {
        if (request.metodoCompensacionId() == null) {
            return null;
        }
        MetodoCompensacion metodo = metodoCompensacionRepository
                .findByIdAndUsuarioId(request.metodoCompensacionId(), pasajero.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Método de compensación no encontrado"));
        if (!metodo.isActivo()) {
            throw new BusinessException("El método de compensación seleccionado está desactivado");
        }
        if (metodo.getTipo() != request.preferenciaCompensacion()) {
            throw new BusinessException("El método seleccionado (" + metodo.getTipo()
                    + ") no coincide con tu preferencia de compensación ("
                    + request.preferenciaCompensacion() + ")");
        }
        return metodo;
    }

    private String terminosAcuerdo(Solicitud solicitud) {
        Viaje viaje = solicitud.getViaje();
        return "Borrador de acuerdo de compensación\n"
                + "Viaje: " + viaje.getDia() + " " + viaje.getFecha() + " a las " + viaje.getHora() + "\n"
                + "Ruta: " + viaje.getRuta().getOrigen() + " → " + viaje.getRuta().getDestino() + "\n"
                + "Pasajero: " + solicitud.getPasajero().getNombre()
                + " (" + solicitud.getPasajero().getCorreoInstitucional() + ")\n"
                + "Conductor: " + viaje.getRuta().getConductor().getNombre() + "\n"
                + "Compensación propuesta: " + solicitud.getPreferenciaCompensacion() + "\n"
                + (solicitud.getMetodoCompensacion() != null
                        ? "Método de pago elegido: " + solicitud.getMetodoCompensacion().getTipo()
                                + " (" + solicitud.getMetodoCompensacion().getDescripcion() + ")\n"
                        : "")
                + "Pendiente de revisión y confirmación por ambas partes.";
    }

    private String normalizarMotivo(String motivo) {
        if (motivo == null || motivo.isBlank()) {
            return null;
        }
        return motivo.trim();
    }

    private String advertenciaPreferencia(Usuario pasajero, Usuario conductor, SolicitudRequest request) {
        Perfil perfilConductor = perfilRepository.findByUsuarioId(conductor.getId()).orElse(null);
        if (perfilConductor == null || perfilConductor.getMetodoCompensacionFavorito() == null) {
            return null;
        }
        if (perfilConductor.getMetodoCompensacionFavorito() != request.preferenciaCompensacion()) {
            return "Tu preferencia de compensación (" + request.preferenciaCompensacion()
                    + ") difiere de la del conductor (" + perfilConductor.getMetodoCompensacionFavorito()
                    + "). Puedes enviarla igualmente.";
        }
        return null;
    }
}

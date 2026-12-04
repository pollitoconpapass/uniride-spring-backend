package com.uniride.agent.tools.pasajero;

import static com.uniride.agent.conversation.Aclaraciones.faltantes;
import static com.uniride.agent.conversation.Aclaraciones.filtrosViaje;
import static com.uniride.agent.conversation.Aclaraciones.salidasAmbiguas;

import com.uniride.agent.confirmation.ConfirmationService;
import com.uniride.agent.conversation.Aclaraciones.Campo;
import com.uniride.agent.conversation.Aclaraciones.Salida;
import com.uniride.agent.conversation.Aclaraciones;
import com.uniride.agent.conversation.IntencionAclarable;
import com.uniride.agent.dto.*;
import com.uniride.agent.support.AgentQueryService;
import com.uniride.dto.requests.SolicitudRequest;
import com.uniride.enums.*;
import com.uniride.exceptions.*;
import com.uniride.services.UsuarioService;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class ViajePasajeroTools {
    private final AgentQueryService consultas;
    private final ConfirmationService confirmaciones;
    private final UsuarioService usuarioService;

    @Tool(description = """
            Busca viajes disponibles para el pasajero por origen, destino, día, fecha, hora o franja horaria.
            Permite búsquedas en lenguaje natural resolviendo fechas relativas (hoy, mañana, próximo lunes)
            y franjas (MADRUGADA, TEMPRANO, MANANA, MEDIODIA, TARDE, NOCHE) o rangos (horaDesde, horaHasta).
            Devuelve diez por página; pagina comienza en cero y hayMas permite ofrecer la siguiente.
            Para próximas salidas sin preferencias, omite todos los filtros. No apliques fecha, hora ni ubicación por defecto.
            """)
    public PaginaAgente<ViajeResumen> buscarViajes(
            @ToolParam(description = "Origen", required = false) String origen,
            @ToolParam(description = "Destino", required = false) String destino,
            @ToolParam(description = "Día de la semana", required = false) String dia,
            @ToolParam(description = "Fecha yyyy-MM-dd", required = false) LocalDate fecha,
            @ToolParam(description = "Hora exacta HH:mm en 24 horas", required = false) LocalTime hora,
            @ToolParam(description = "Hora mínima HH:mm en 24 horas para rango", required = false) LocalTime horaDesde,
            @ToolParam(description = "Hora máxima HH:mm en 24 horas para rango", required = false) LocalTime horaHasta,
            @ToolParam(description = "Franja horaria: MADRUGADA, TEMPRANO, MANANA, MEDIODIA, TARDE o NOCHE", required = false)
            String franja,
            @ToolParam(description = "Página desde cero", required = false) Integer pagina) {
        if (horaDesde == null && horaHasta == null && blanco(franja)) {
            return consultas.buscar(origen, destino, dia, fecha, hora, pagina);
        }
        return consultas.buscar(origen, destino, dia, fecha, hora, horaDesde, horaHasta, franja, pagina);
    }

    public PaginaAgente<ViajeResumen> buscarViajes(String origen, String destino, String dia,
            LocalDate fecha, LocalTime hora, Integer pagina) {
        return buscarViajes(origen, destino, dia, fecha, hora, null, null, null, pagina);
    }

    public List<ViajeResumen> buscarViajes(String origen, String destino, String dia, LocalTime hora) {
        return buscarViajes(origen, destino, dia, null, hora, null, null, null, null).items();
    }

    @Tool(description = "Consulta solicitudes propias del pasajero, diez por página. pagina inicia en cero; hayMas indica otra página.")
    public PaginaAgente<ViajeResumen> consultarMisSolicitudes(
            @ToolParam(description = "Estado de solicitud", required = false) EstadoSolicitud estado,
            @ToolParam(description = "Página desde cero", required = false) Integer pagina) {
        return consultas.solicitudes(estado, pagina);
    }

    public List<ViajeResumen> consultarMisSolicitudes(EstadoSolicitud estado) {
        return consultarMisSolicitudes(estado, null).items();
    }

    @Tool(description = """
            Prepara pedir un cupo, inscribirse o reservar un asiento en una salida. No envía la solicitud.
            Usa origen, destino, día, fecha y hora conocidos. Si la referencia es a un resultado reciente,
            invoca aunque falten argumentos; Java lo resuelve y pide elegir si es ambiguo. Nunca envíes IDs.
            """)
    public OperacionResumen solicitarUnirse(
            @ToolParam(description = "Origen", required = false) String origen,
            @ToolParam(description = "Destino", required = false) String destino,
            @ToolParam(description = "Día", required = false) String dia,
            @ToolParam(description = "Fecha yyyy-MM-dd", required = false) LocalDate fecha,
            @ToolParam(description = "Hora HH:mm en 24 horas", required = false) LocalTime hora,
            @ToolParam(description = "Preferencia DINERO, GASOLINA o FAVOR", required = false) TipoCompensacion preferencia,
            ToolContext contexto) {
        if (!rol(Rol.PASAJERO))
            return new OperacionResumen(EstadoOperacion.ERROR, null, "Solo un pasajero puede solicitar un cupo.");
        if (contexto != null && contexto.getContext().get(IntencionAclarable.CONTEXTO_CUPO) instanceof IntencionAclarable.Borrador cupo) {
            if (cupo.formularioViaje() != null) return new OperacionResumen(EstadoOperacion.DATOS_FALTANTES, null,
                    "¿En cuál de estos viajes quieres solicitar un cupo?").conAclaracion(cupo.formularioViaje());
            if (cupo.viajeElegido() != null && preferencia != null) {
                try {
                    return confirmaciones.prepararSolicitudDeViajeConsultado(cupo.viajeElegido(), new SolicitudRequest(null, preferencia, null));
                } catch (BusinessException | ResourceNotFoundException invalido) {
                    return new OperacionResumen(EstadoOperacion.ERROR, null,
                            invalido.getMessage() + ". Busca viajes disponibles para elegir otra salida.");
                }
            }
        }
        var correcciones = filtrosViaje(origen, destino, dia);
        if (preferencia == null && correcciones.isEmpty())
            return new OperacionResumen(EstadoOperacion.DATOS_FALTANTES, null,
                    "Indica cómo prefieres compensar: DINERO, GASOLINA o FAVOR.")
                    .conAclaracion(Aclaraciones.crear("solicitarUnirse", Campo.COMPENSACION.obligatorio()).conOpcionesRapidas());
        if (preferencia == null) correcciones.add(Campo.COMPENSACION.obligatorio());
        if (!correcciones.isEmpty()) return faltantes("solicitarUnirse", correcciones);
        try {
            var viajes = consultas.identificarViajes(origen, destino, dia, fecha, hora);
            if (viajes.isEmpty())
                return new OperacionResumen(EstadoOperacion.NO_ENCONTRADO, null, "No encontré un viaje con esos datos.");
            if (viajes.getTotalElements() > 1)
                return salidasAmbiguas("solicitarUnirse", new OperacionResumen(EstadoOperacion.AMBIGUO, null,
                        "Coinciden varios viajes: " + viajes.stream()
                                .map(v -> v.fecha() + " " + v.hora() + " " + v.origen() + " → " + v.destino())
                                .collect(Collectors.joining("; ")) + ". Indica un dato que distinga el viaje."),
                        viajes.getTotalElements() == viajes.getNumberOfElements(), viajes.stream()
                                .map(v -> new Salida(v.origen(), v.destino(), v.fecha(), v.hora())).toList());
            if (sinFiltros(origen, destino, dia, fecha, hora)) return identificarSalida("solicitarUnirse");
            return confirmaciones.prepararSolicitud(viajes.getContent().getFirst().viajeId(),
                    new SolicitudRequest(null, preferencia, null));
        } catch (BusinessException | CamposInvalidosException | ResourceNotFoundException | NoPermitidoException e) {
            return new OperacionResumen(EstadoOperacion.ERROR, null, e.getMessage());
        }
    }

    public OperacionResumen solicitarUnirse(String origen, String destino, String dia, LocalDate fecha, LocalTime hora,
                                            TipoCompensacion preferencia) {
        return solicitarUnirse(origen, destino, dia, fecha, hora, preferencia, null);
    }

    @Tool(description = """
            Prepara cancelar una solicitud pendiente o una participación aceptada del pasajero.
            Al cancelar una aceptada se libera su cupo. El viaje continúa programado.
            Si hay varias coincidencias, Java pide elegir la solicitud. El cambio requiere confirmación.
            """)
    public OperacionResumen cancelarSolicitud(
            @ToolParam(description = "Origen", required = false) String origen,
            @ToolParam(description = "Destino", required = false) String destino,
            @ToolParam(description = "Día de la semana", required = false) String dia,
            @ToolParam(description = "Fecha yyyy-MM-dd", required = false) LocalDate fecha,
            @ToolParam(description = "Hora HH:mm en 24 horas", required = false) LocalTime hora,
            @ToolParam(description = "true solo si pidió cancelar todas las solicitudes pendientes", required = false) Boolean todas,
            ToolContext contexto) {
        if (!rol(Rol.PASAJERO))
            return new OperacionResumen(EstadoOperacion.ERROR, null, "Solo un pasajero puede cancelar solicitudes propias.");
        var correcciones = filtrosViaje(origen, destino, dia);
        if (!correcciones.isEmpty()) return faltantes("cancelarSolicitud", correcciones);
        try {
            var turno = contexto != null && contexto.getContext().get(IntencionAclarable.CONTEXTO_CONTINUACION)
                    instanceof IntencionAclarable.Continuacion continuacion ? continuacion : null;
            var borrador = turno == null ? null : turno.borrador();
            var seleccion = borrador == null ? null : borrador.cancelacion();
            var elegida = seleccion == null ? null : seleccion.elegida();
            Long viajeConsultado = elegida != null ? elegida.viajeId()
                    : borrador != null && borrador.viajeElegido() != null ? borrador.viajeElegido().viajeId() : null;
            EstadoSolicitud estado = Boolean.TRUE.equals(todas) ? EstadoSolicitud.PENDIENTE
                    : seleccion == null ? null : seleccion.filtro();
            if (estado == null && borrador != null && borrador.viajeElegido() != null)
                estado = borrador.viajeElegido().estadoSolicitud();
            var candidatas = consultas.candidatasCancelacion(origen, destino, dia, fecha, hora, estado, viajeConsultado);
            if (elegida != null) {
                if (!candidatas.contains(elegida))
                    return new OperacionResumen(EstadoOperacion.ERROR, null,
                            "La solicitud elegida cambió o ya no se puede cancelar. Consulta tus solicitudes y vuelve a elegir.");
                candidatas = List.of(elegida);
            }
            if (candidatas.isEmpty()) {
                return new OperacionResumen(EstadoOperacion.NO_ENCONTRADO, null,
                        estado == null ? "No encontré solicitudes propias cancelables con esos datos."
                                : "No encontré solicitudes propias cancelables en estado " + estado + ".");
            }
            if (candidatas.size() > 1 && !Boolean.TRUE.equals(todas)) {
                var resultado = new OperacionResumen(EstadoOperacion.AMBIGUO, null,
                        "Encontré varias solicitudes cancelables. Indica cuál quieres cancelar.");
                if (turno == null) return resultado;
                if (candidatas.size() > 10) return resultado.conAclaracion(Aclaraciones.alternativa(
                        "cancelarSolicitud", Campo.ORIGEN, Campo.DESTINO, Campo.FECHA, Campo.HORA));
                var conOpciones = borrador.conSolicitudesCancelables(candidatas);
                turno.actualizar().accept(conOpciones);
                return resultado.conAclaracion(conOpciones.formularioSolicitud());
            }
            return confirmaciones.prepararCancelacionSolicitudes(candidatas);
        } catch (CamposInvalidosException e) {
            return new OperacionResumen(EstadoOperacion.DATOS_FALTANTES, null, e.getMessage())
                    .conAclaracion(Aclaraciones.alternativa("cancelarSolicitud", Campo.ORIGEN, Campo.DESTINO,
                            Campo.FECHA, Campo.HORA));
        } catch (BusinessException | ResourceNotFoundException | NoPermitidoException e) {
            return new OperacionResumen(EstadoOperacion.ERROR, null, e.getMessage());
        }
    }

    public OperacionResumen cancelarSolicitud(String origen, String destino, String dia, LocalDate fecha, LocalTime hora,
                                              Boolean todas) {
        return cancelarSolicitud(origen, destino, dia, fecha, hora, todas, null);
    }

    private static OperacionResumen identificarSalida(String operacion) {
        return new OperacionResumen(EstadoOperacion.DATOS_FALTANTES, null, "Indica un dato que identifique el viaje.")
                .conAclaracion(Aclaraciones.alternativa(operacion, Campo.ORIGEN, Campo.DESTINO, Campo.FECHA, Campo.HORA));
    }

    private boolean sinFiltros(String origen, String destino, String dia, LocalDate fecha, LocalTime hora) {
        return blanco(origen) && blanco(destino) && blanco(dia) && fecha == null && hora == null;
    }

    private boolean rol(Rol role) { return usuarioService.usuarioActual().getRolPrincipal() == role; }
    private boolean blanco(String value) { return value == null || value.isBlank(); }
}

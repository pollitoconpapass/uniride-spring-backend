package com.uniride.repositories;

import com.uniride.entities.Viaje;
import jakarta.persistence.LockModeType;
import com.uniride.enums.EstadoViaje;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ViajeRepository extends JpaRepository<Viaje, Long> {

    String VIAJES_FUTUROS_PROGRAMADOS = "SELECT v FROM Viaje v JOIN v.ruta r "
            + "WHERE (v.fecha > :hoy OR (v.fecha = :hoy AND v.hora > :horaActual)) "
            + "AND v.estado = :estado AND r.estado <> :rutaEliminada ";
    String FILTROS_HORARIO = "AND LOWER(v.dia) = COALESCE(:dia, LOWER(v.dia)) "
            + "AND v.hora = COALESCE(:hora, v.hora) AND v.fecha = COALESCE(:fecha, v.fecha) ";

    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = {"ruta.conductor"})
    @Query("SELECT v FROM Viaje v WHERE v.ruta.conductor.id = :conductorId "
            + "AND v.estado = COALESCE(:estado, v.estado) "
            + "ORDER BY v.fecha DESC, v.hora DESC, v.id DESC")
    Page<Viaje> consultarViajesAgente(@Param("conductorId") Long conductorId,
            @Param("estado") EstadoViaje estado, Pageable pageable);

    /** Agent identification: conductor-owned, same filters the passenger search applies. */
    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = {"ruta.conductor"})
    @Query("SELECT v FROM Viaje v JOIN v.ruta r "
            + "WHERE r.conductor.id = :conductorId AND v.estado = :estado AND r.estado <> :rutaEliminada "
            + "AND LOWER(r.origen) LIKE CONCAT('%', COALESCE(:origen, ''), '%') ESCAPE '!' "
            + "AND LOWER(r.destino) LIKE CONCAT('%', COALESCE(:destino, ''), '%') ESCAPE '!' "
            + "AND LOWER(v.dia) = COALESCE(:dia, LOWER(v.dia)) "
            + "AND v.hora = COALESCE(:hora, v.hora) "
            + "AND v.fecha = COALESCE(:fecha, v.fecha) "
            + "AND (v.fecha > :hoy OR (v.fecha = :hoy AND v.hora > :horaActual)) "
            + "ORDER BY v.fecha ASC, v.hora ASC, v.id ASC")
    Page<Viaje> identificarViajesAgente(@Param("conductorId") Long conductorId,
            @Param("origen") String origen, @Param("destino") String destino,
            @Param("dia") String dia, @Param("hora") LocalTime hora, @Param("fecha") LocalDate fecha,
            @Param("estado") EstadoViaje estado,
            @Param("rutaEliminada") com.uniride.enums.EstadoRuta rutaEliminada,
            @Param("hoy") LocalDate hoy, @Param("horaActual") LocalTime horaActual,
            Pageable pageable);

    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = {"ruta.conductor"})
    @Query("SELECT v FROM Viaje v JOIN v.ruta r WHERE r.conductor.id = :conductorId "
            + "AND v.id = COALESCE(:viajeId, v.id) AND v.estado IN :estados "
            + "AND LOWER(r.origen) LIKE CONCAT('%', COALESCE(:origen, ''), '%') ESCAPE '!' "
            + "AND LOWER(r.destino) LIKE CONCAT('%', COALESCE(:destino, ''), '%') ESCAPE '!' "
            + "AND v.fecha = COALESCE(:fecha, v.fecha) AND v.hora = COALESCE(:hora, v.hora) "
            + "ORDER BY v.fecha ASC, v.hora ASC, v.id ASC")
    Page<Viaje> buscarCoordinacionConductor(Long conductorId, Long viajeId, List<EstadoViaje> estados,
            String origen, String destino, LocalDate fecha, LocalTime hora, Pageable pageable);

    Page<Viaje> findByRutaIdOrderByFechaAscHoraAsc(Long rutaId, Pageable pageable);

    Optional<Viaje> findByIdAndRutaConductorId(Long id, Long conductorId);

    // Cierre 11.3: los cambios de estado se serializan con la aceptacion de cupos.
    // La consulta de solo lectura findByIdAndRutaConductorId NO se bloquea.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT v FROM Viaje v WHERE v.id = :id "
            + "AND v.ruta.id IN (SELECT r.id FROM Ruta r WHERE r.conductor.id = :conductorId)")
    Optional<Viaje> bloquearParaConductor(@Param("id") Long id,
            @Param("conductorId") Long conductorId);

    // 11.2: bloquear la fila del viaje (SELECT ... FOR UPDATE en PostgreSQL)
    // para serializar las aceptaciones que compiten por los mismos cupos.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT v FROM Viaje v WHERE v.id = :viajeId")
    Optional<Viaje> bloquearParaAceptar(@Param("viajeId") Long viajeId);

    boolean existsByRutaId(Long rutaId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT v FROM Viaje v WHERE v.ruta.id = :rutaId ORDER BY v.id")
    List<Viaje> findByRutaId(@Param("rutaId") Long rutaId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT v FROM Viaje v WHERE v.estado = :estado AND v.confirmado = false "
            + "AND (v.fecha < :fecha OR (v.fecha = :fecha AND v.hora < :hora)) ORDER BY v.id")
    List<Viaje> bloquearVencidos(@Param("estado") EstadoViaje estado,
            @Param("fecha") LocalDate fecha, @Param("hora") LocalTime hora);

    // US09: una sola consulta para calcular el estado de las rutas del conductor.
    @Query("SELECT v FROM Viaje v WHERE v.ruta.conductor.id = :conductorId")
    List<Viaje> buscarTodosPorConductor(@Param("conductorId") Long conductorId);

    long countByRutaConductorIdAndEstado(Long conductorId, EstadoViaje estado);

    long countByEstadoAndCanceladoPorId(EstadoViaje estado, Long usuarioId);

    @Query("SELECT COUNT(v) FROM Viaje v WHERE v.estado = :estado "
            + "AND v.canceladoPor IS NOT NULL AND v.canceladoPor.id <> :usuarioId "
            + "AND (v.ruta.conductor.id = :usuarioId OR EXISTS "
            + "(SELECT s.id FROM Solicitud s WHERE s.viaje = v AND s.pasajero.id = :usuarioId "
            + "AND s.afectadaPorCancelacionViaje = true))")
    long contarCanceladosPorTerceros(@Param("usuarioId") Long usuarioId,
            @Param("estado") EstadoViaje estado);

    @Query("SELECT v.dia, COUNT(v) FROM Viaje v "
            + "WHERE v.ruta.conductor.id = :conductorId AND v.estado = :estado "
            + "GROUP BY v.dia")
    List<Object[]> frecuenciaPorDiaComoConductor(@Param("conductorId") Long conductorId,
            @Param("estado") EstadoViaje estado);

    @Query("SELECT r.origen, r.destino, COUNT(v) FROM Viaje v JOIN v.ruta r "
            + "WHERE r.conductor.id = :conductorId AND v.estado = :estado "
            + "GROUP BY r.origen, r.destino ORDER BY COUNT(v) DESC")
    List<Object[]> rankingRutasComoConductor(@Param("conductorId") Long conductorId,
            @Param("estado") EstadoViaje estado);

    @Query("SELECT r.origen, r.destino, COUNT(p) FROM Penalidad p JOIN p.viaje v JOIN v.ruta r "
            + "WHERE r.conductor.id = :conductorId AND p.usuario.id = :conductorId "
            + "GROUP BY r.origen, r.destino")
    List<Object[]> penalidadesPorRutaComoConductor(@Param("conductorId") Long conductorId);

    /**
     * US10: filtra y clasifica por relevancia ANTES de aplicar la paginacion.
     * Primero van las coincidencias exactas de origen/destino, luego las parciales,
     * a igualdad de relevancia salen los viajes mas proximos.
     * No se muestran viajes llenos, rutas eliminadas o salidas ya ocurridas.
     * Se preserva buscarViajes() para los consumidores y tests existentes.
     */
    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = {"ruta.conductor"})
    @Query(VIAJES_FUTUROS_PROGRAMADOS
            + "AND v.pasajeros < r.capacidadMaxima "
            + "AND LOWER(r.origen) LIKE CONCAT('%', COALESCE(:origen, ''), '%') "
            + "AND LOWER(r.destino) LIKE CONCAT('%', COALESCE(:destino, ''), '%') "
            + FILTROS_HORARIO
            + "AND LOWER(r.origen) LIKE CONCAT('%', COALESCE(:distrito, ''), '%') "
            + "ORDER BY "
            + "(CASE WHEN COALESCE(:origen, '') = '' OR LOWER(r.origen) = :origen THEN 0 ELSE 4 END "
            + "+ CASE WHEN COALESCE(:destino, '') = '' OR LOWER(r.destino) = :destino THEN 0 ELSE 3 END "
            + "+ CASE WHEN COALESCE(:distrito, '') = '' OR LOWER(r.origen) = :distrito THEN 0 ELSE 1 END) ASC, "
            + "v.fecha ASC, v.hora ASC, v.id ASC")
    Page<Viaje> buscarViajesRelevantesPorFecha(
            @Param("origen") String origen, @Param("destino") String destino,
            @Param("dia") String dia, @Param("hora") LocalTime hora,
            @Param("distrito") String distrito, @Param("estado") EstadoViaje estado,
            @Param("rutaEliminada") com.uniride.enums.EstadoRuta rutaEliminada,
            @Param("hoy") LocalDate hoy, @Param("horaActual") LocalTime horaActual,
            @Param("fecha") LocalDate fecha,
            Pageable pageable);

    /** US30: natural-language trip search supporting time windows alongside exact filters. */
    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = {"ruta.conductor"})
    @Query(VIAJES_FUTUROS_PROGRAMADOS
            + "AND v.pasajeros < r.capacidadMaxima "
            + "AND LOWER(r.origen) LIKE CONCAT('%', COALESCE(:origen, ''), '%') "
            + "AND LOWER(r.destino) LIKE CONCAT('%', COALESCE(:destino, ''), '%') "
            + FILTROS_HORARIO
            + "AND v.hora >= COALESCE(:horaDesde, v.hora) "
            + "AND v.hora <= COALESCE(:horaHasta, v.hora) "
            + "AND LOWER(r.origen) LIKE CONCAT('%', COALESCE(:distrito, ''), '%') "
            + "ORDER BY "
            + "(CASE WHEN COALESCE(:origen, '') = '' OR LOWER(r.origen) = :origen THEN 0 ELSE 4 END "
            + "+ CASE WHEN COALESCE(:destino, '') = '' OR LOWER(r.destino) = :destino THEN 0 ELSE 3 END "
            + "+ CASE WHEN COALESCE(:distrito, '') = '' OR LOWER(r.origen) = :distrito THEN 0 ELSE 1 END) ASC, "
            + "v.fecha ASC, v.hora ASC, v.id ASC")
    Page<Viaje> buscarViajesRelevantesPorFechaYRango(
            @Param("origen") String origen, @Param("destino") String destino,
            @Param("dia") String dia, @Param("hora") LocalTime hora,
            @Param("horaDesde") LocalTime horaDesde, @Param("horaHasta") LocalTime horaHasta,
            @Param("distrito") String distrito, @Param("estado") EstadoViaje estado,
            @Param("rutaEliminada") com.uniride.enums.EstadoRuta rutaEliminada,
            @Param("hoy") LocalDate hoy, @Param("horaActual") LocalTime horaActual,
            @Param("fecha") LocalDate fecha,
            Pageable pageable);

    /** US29: public departures with seats or accepted trips of the authenticated passenger. */
    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = {"ruta.conductor"})
    @Query(VIAJES_FUTUROS_PROGRAMADOS + FILTROS_HORARIO
            + "AND v.id = COALESCE(:viajeId, v.id) "
            + "AND ((:soloPropios = false AND v.pasajeros < r.capacidadMaxima) "
            + "OR EXISTS (SELECT s.id FROM Solicitud s "
            + "WHERE s.viaje = v AND s.pasajero.id = :pasajeroId "
            + "AND s.estado = com.uniride.enums.EstadoSolicitud.ACEPTADA)) "
            + "AND LOCATE(COALESCE(:origen, ''), LOWER(r.origen)) > 0 "
            + "AND LOCATE(COALESCE(:destino, ''), LOWER(r.destino)) > 0 "
            + "AND LOWER(r.conductor.nombre) = COALESCE(:conductor, LOWER(r.conductor.nombre)) "
            + "ORDER BY v.fecha ASC, v.hora ASC, v.id ASC")
    Page<Viaje> identificarParaContribucion(@Param("pasajeroId") Long pasajeroId,
            @Param("soloPropios") boolean soloPropios, @Param("viajeId") Long viajeId,
            @Param("origen") String origen, @Param("destino") String destino,
            @Param("conductor") String conductor, @Param("dia") String dia,
            @Param("hora") LocalTime hora, @Param("fecha") LocalDate fecha,
            @Param("estado") EstadoViaje estado, @Param("rutaEliminada") com.uniride.enums.EstadoRuta rutaEliminada,
            @Param("hoy") LocalDate hoy, @Param("horaActual") LocalTime horaActual, Pageable pageable);

    /** Preserve existing consumers while sharing the exact same availability predicates. */
    default Page<Viaje> buscarViajesRelevantes(String origen, String destino, String dia, LocalTime hora,
            String distrito, EstadoViaje estado, com.uniride.enums.EstadoRuta rutaEliminada,
            LocalDate hoy, LocalTime horaActual, Pageable pageable) {
        return buscarViajesRelevantesPorFecha(origen, destino, dia, hora, distrito,
                estado, rutaEliminada, hoy, horaActual, null, pageable);
    }

    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = {"ruta"})
    @Query("SELECT v FROM Viaje v WHERE v.ruta.conductor.id = :conductorId "
            + "AND (v.estado <> :programado OR v.fecha <= :hoy) "
            + "ORDER BY v.fecha DESC, v.hora DESC")
    List<Viaje> historialComoConductor(@Param("conductorId") Long conductorId,
            @Param("programado") EstadoViaje programado, @Param("hoy") LocalDate hoy);

    @Query("SELECT v FROM Viaje v JOIN v.ruta r "
            + "WHERE v.fecha >= CURRENT_DATE AND v.estado = :estado "
            + "AND LOWER(r.origen) = COALESCE(:origen, LOWER(r.origen)) "
            + "AND LOWER(r.destino) = COALESCE(:destino, LOWER(r.destino)) "
            + "AND LOWER(v.dia) = COALESCE(:dia, LOWER(v.dia)) "
            + "AND v.hora = COALESCE(:hora, v.hora) "
            + "AND LOWER(r.origen) LIKE COALESCE(:distrito, '%') "
            + "ORDER BY v.fecha ASC, v.hora ASC")
    Page<Viaje> buscarViajes(@Param("origen") String origen, @Param("destino") String destino,
            @Param("dia") String dia, @Param("hora") LocalTime hora,
            @Param("distrito") String distrito, @Param("estado") EstadoViaje estado,
            Pageable pageable);

    @Query("SELECT v FROM Viaje v WHERE v.ruta.conductor.id = :conductorId "
            + "AND v.confirmado = false AND v.estado = :estado "
            + "AND v.fecha BETWEEN :desde AND :hasta ORDER BY v.id")
    List<Viaje> buscarPendientesDeConfirmacion(@Param("conductorId") Long conductorId,
            @Param("estado") EstadoViaje estado, @Param("desde") LocalDate desde,
            @Param("hasta") LocalDate hasta);

    // Bloqueo de filas durante el ciclo de recordatorios para impedir dos envios
    // simultaneos en distintas ejecuciones del scheduler.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT v FROM Viaje v "
            + "WHERE v.confirmado = false "
            + "AND v.recordatorioEnviado = false "
            + "AND v.estado = :estado "
            + "AND v.fecha BETWEEN :desde AND :hasta ORDER BY v.id")
    List<Viaje> buscarPendientesDeConfirmacionAutomaticos(
            @Param("estado") EstadoViaje estado,
            @Param("desde") LocalDate desde,
            @Param("hasta") LocalDate hasta);
}

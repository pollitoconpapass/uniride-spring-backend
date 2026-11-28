package com.uniride.repositories;

import com.uniride.entities.Solicitud;
import com.uniride.enums.EstadoSolicitud;
import com.uniride.enums.EstadoViaje;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SolicitudRepository extends JpaRepository<Solicitud, Long> {

    long countByViajeIdAndEstado(Long viajeId, EstadoSolicitud estado);

    // 11.4: acceso a perfiles solo con relacion real entre conductor y pasajero.
    @Query("SELECT COUNT(s) > 0 FROM Solicitud s "
            + "WHERE s.pasajero.id = :pasajeroId "
            + "AND s.viaje.ruta.conductor.id = :conductorId")
    boolean existeSolicitudPasajeroParaConductor(
            @Param("pasajeroId") Long pasajeroId,
            @Param("conductorId") Long conductorId);

    // Cierre transversal: protege el historial antes de eliminar un viaje sin actividad.
    boolean existsByViajeId(Long viajeId);

    boolean existsByViajeIdAndPasajeroIdAndEstadoIn(Long viajeId, Long pasajeroId,
            Collection<EstadoSolicitud> estados);

    Optional<Solicitud> findByIdAndPasajeroId(Long id, Long pasajeroId);

    /** Agent identification: own requests still cancellable, ordered by trip to keep lock order stable. */
    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = {"viaje.ruta"})
    @Query("SELECT s FROM Solicitud s "
            + "WHERE s.pasajero.id = :pasajeroId AND s.estado IN :estados "
            + "AND s.viaje.id = COALESCE(:viajeId, s.viaje.id) "
            + "AND s.viaje.estado = com.uniride.enums.EstadoViaje.PROGRAMADO "
            + "AND (s.viaje.fecha > :hoy OR (s.viaje.fecha = :hoy AND s.viaje.hora > :ahora)) "
            + "AND LOWER(s.viaje.ruta.origen) LIKE CONCAT('%', COALESCE(:origen, ''), '%') ESCAPE '!' "
            + "AND LOWER(s.viaje.ruta.destino) LIKE CONCAT('%', COALESCE(:destino, ''), '%') ESCAPE '!' "
            + "AND LOWER(s.viaje.dia) = COALESCE(:dia, LOWER(s.viaje.dia)) "
            + "AND s.viaje.hora = COALESCE(:hora, s.viaje.hora) "
            + "AND s.viaje.fecha = COALESCE(:fecha, s.viaje.fecha) "
            + "ORDER BY s.viaje.id ASC, s.id ASC")
    Page<Solicitud> buscarCancelablesAgente(@Param("pasajeroId") Long pasajeroId,
            @Param("estados") Collection<EstadoSolicitud> estados, @Param("viajeId") Long viajeId, @Param("origen") String origen,
            @Param("destino") String destino, @Param("dia") String dia,
            @Param("hora") LocalTime hora, @Param("fecha") LocalDate fecha,
            @Param("hoy") LocalDate hoy, @Param("ahora") LocalTime ahora, Pageable pageable);

    // 11.3: consultar solo el ID, bloquear el viaje y despues releer la solicitud.
    @Query("SELECT s.viaje.id FROM Solicitud s "
            + "WHERE s.id = :solicitudId AND s.pasajero.id = :pasajeroId")
    Optional<Long> buscarViajeIdParaCancelar(@Param("solicitudId") Long solicitudId,
            @Param("pasajeroId") Long pasajeroId);

    Optional<Solicitud> findByIdAndViajeRutaConductorId(Long id, Long conductorId);

    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = {"viaje.ruta", "pasajero"})
    @Query("""
            SELECT s FROM Solicitud s JOIN s.viaje v JOIN v.ruta r JOIN s.pasajero p
            WHERE r.conductor.id = :conductorId AND s.id = COALESCE(:solicitudId, s.id)
                AND v.id = COALESCE(:viajeId, v.id) AND s.estado = COALESCE(:estado, s.estado)
                AND LOWER(r.origen) LIKE CONCAT('%', COALESCE(:origen, ''), '%') ESCAPE '!'
                AND LOWER(r.destino) LIKE CONCAT('%', COALESCE(:destino, ''), '%') ESCAPE '!'
                AND LOWER(CONCAT(p.nombre, ' ', COALESCE(p.apellidos, '')))
                    LIKE CONCAT('%', COALESCE(:pasajero, ''), '%') ESCAPE '!'
                AND v.fecha = COALESCE(:fecha, v.fecha) AND v.hora = COALESCE(:hora, v.hora)
            ORDER BY s.fechaCreacion DESC, s.id DESC
            """)
    Page<Solicitud> buscarRecibidasAgente(Long conductorId, Long viajeId, Long solicitudId, EstadoSolicitud estado,
            String origen, String destino, LocalDate fecha, LocalTime hora, String pasajero, Pageable pageable);

    // 11.2: obtener solo el ID evita cargar una entidad Viaje obsoleta antes del bloqueo.
    // El filtro de conductor evita exponer solicitudes ajenas.
    @Query("SELECT s.viaje.id FROM Solicitud s "
            + "WHERE s.id = :solicitudId AND s.viaje.ruta.conductor.id = :conductorId")
    Optional<Long> buscarViajeIdParaAceptar(
            @Param("solicitudId") Long solicitudId,
            @Param("conductorId") Long conductorId);

    // US14: solicitudes por ruta. El conductor se valida primero a nivel de ruta.
    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = {"viaje.ruta", "pasajero", "acuerdo"})
    List<Solicitud> findByViajeRutaIdInOrderByFechaCreacionDesc(Collection<Long> rutaIds);

    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = {"viaje.ruta", "pasajero", "acuerdo"})
    List<Solicitud> findByViajeRutaIdInAndEstadoOrderByFechaCreacionDesc(Collection<Long> rutaIds, EstadoSolicitud estado);

    List<Solicitud> findByViajeRutaIdOrderByFechaCreacionDesc(Long rutaId);

    List<Solicitud> findByViajeRutaIdAndEstadoOrderByFechaCreacionDesc(
            Long rutaId, EstadoSolicitud estado);

    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = {"viaje.ruta.conductor", "pasajero", "metodoCompensacion", "acuerdo"})
    Page<Solicitud> findByPasajeroId(Long pasajeroId, Pageable pageable);

    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = {"viaje.ruta.conductor", "pasajero", "metodoCompensacion", "acuerdo"})
    Page<Solicitud> findByViajeIdOrderByFechaCreacionDesc(Long viajeId, Pageable pageable);

    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = {"pasajero"})
    List<Solicitud> findByViajeIdAndEstadoIn(Long viajeId, Collection<EstadoSolicitud> estados);

    /**
     * US13: los elementos historicos se filtran en BD ANTES de paginar.
     * Incluye solicitudes finalizadas y las ligadas a salidas anteriores a ahora.
     * El usuario solo puede consultar las solicitudes propias.
     */
    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = {"viaje.ruta.conductor", "pasajero", "metodoCompensacion", "acuerdo"})
    @Query("SELECT s FROM Solicitud s WHERE s.pasajero.id = :pasajeroId "
            + "AND (s.viaje.fecha < :hoy "
            + "OR (s.viaje.fecha = :hoy AND s.viaje.hora < :horaActual) "
            + "OR s.viaje.estado IN :estadosViajeFinal "
            + "OR s.estado IN :estadosSolicitudFinal) "
            + "ORDER BY s.fechaCreacion DESC, s.id DESC")
    Page<Solicitud> buscarHistorialUS13(
            @Param("pasajeroId") Long pasajeroId,
            @Param("hoy") LocalDate hoy,
            @Param("horaActual") LocalTime horaActual,
            @Param("estadosViajeFinal") Collection<EstadoViaje> estadosViajeFinal,
            @Param("estadosSolicitudFinal") Collection<EstadoSolicitud> estadosSolicitudFinal,
            Pageable pageable);

    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = {"viaje.ruta.conductor", "pasajero", "metodoCompensacion", "acuerdo"})
    @Query("SELECT s FROM Solicitud s WHERE s.pasajero.id = :pasajeroId AND s.estado = :estado "
            + "ORDER BY s.fechaCreacion DESC")
    Page<Solicitud> buscarPorPasajeroYEstado(@Param("pasajeroId") Long pasajeroId,
            @Param("estado") EstadoSolicitud estado, Pageable pageable);

    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = {"viaje.ruta.conductor", "pasajero", "metodoCompensacion", "acuerdo"})
    @Query("SELECT s FROM Solicitud s WHERE s.viaje.id = :viajeId AND s.estado = :estado "
            + "ORDER BY s.fechaCreacion DESC")
    Page<Solicitud> buscarPorViajeYEstado(@Param("viajeId") Long viajeId,
            @Param("estado") EstadoSolicitud estado, Pageable pageable);

    @Query("SELECT COUNT(s) FROM Solicitud s "
            + "WHERE s.pasajero.id = :pasajeroId AND s.estado = :aceptada "
            + "AND s.viaje.estado = :estadoViaje")
    long contarRealizadosComoPasajero(@Param("pasajeroId") Long pasajeroId,
            @Param("aceptada") EstadoSolicitud aceptada,
            @Param("estadoViaje") EstadoViaje estadoViaje);

    @Query("SELECT s.viaje.dia, COUNT(s) FROM Solicitud s "
            + "WHERE s.pasajero.id = :pasajeroId AND s.estado = :aceptada "
            + "AND s.viaje.estado = :estadoViaje GROUP BY s.viaje.dia")
    List<Object[]> frecuenciaPorDiaComoPasajero(@Param("pasajeroId") Long pasajeroId,
            @Param("aceptada") EstadoSolicitud aceptada,
            @Param("estadoViaje") EstadoViaje estadoViaje);

    @Query("SELECT COUNT(DISTINCT s.viaje.id) FROM Solicitud s "
            + "WHERE s.pasajero.id = :pasajeroId AND s.viaje.estado = :estadoViaje")
    long contarViajesCanceladosComoPasajero(@Param("pasajeroId") Long pasajeroId,
            @Param("estadoViaje") EstadoViaje estadoViaje);

    @Query("SELECT COUNT(DISTINCT s.viaje.id) FROM Solicitud s "
            + "WHERE s.pasajero.id = :pasajeroId AND s.viaje.estado = :estadoViaje "
            + "AND s.afectadaPorCancelacionViaje = true "
            + "AND s.viaje.canceladoPor IS NOT NULL AND s.viaje.canceladoPor.id <> :pasajeroId")
    long contarViajesCanceladosPorTerceros(@Param("pasajeroId") Long pasajeroId,
            @Param("estadoViaje") EstadoViaje estadoViaje);

    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = {"viaje.ruta.conductor", "pasajero", "metodoCompensacion", "acuerdo"})
    @Query("SELECT s FROM Solicitud s WHERE s.pasajero.id = :pasajeroId "
            + "AND s.estado IN :estados ORDER BY s.viaje.fecha DESC, s.viaje.hora DESC")
    List<Solicitud> historialComoPasajero(@Param("pasajeroId") Long pasajeroId,
            @Param("estados") Collection<EstadoSolicitud> estados);
}

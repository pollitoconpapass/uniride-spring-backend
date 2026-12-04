package com.uniride.agent.conversation;

import static com.uniride.agent.conversation.Aclaraciones.Campo.*;
import static com.uniride.agent.support.AgentText.normalizar;

import com.uniride.agent.conversation.Aclaraciones.Campo;
import com.uniride.agent.dto.AclaracionAgente;
import com.uniride.agent.dto.ViajeResumen;
import com.uniride.agent.dto.OpcionAclaracion;
import com.uniride.agent.dto.SolicitudResumen;
import com.uniride.enums.EstadoSolicitud;
import com.uniride.enums.Rol;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/** Bounded input for route and trip callbacks. A continuation can change only prompted fields. */
public final class IntencionAclarable {
    public static final String CONTEXTO_CUPO = "seleccionCupo";
    private static final String INICIO = "^(?:por favor,? )?(?:ahora )?(?:(?:quiero|quisiera|necesito|puedes|podrias|ayudame a) )?";
    private static final Pattern OTRA_CREACION = Pattern.compile(INICIO + "cre(?:a|ar) (?:otr[oa]|un[oa] mas)$");
    private static final Pattern CAMBIAR_HORA = Pattern.compile(INICIO + "(?:cambia|cambiar|modifica|modificar) la hora$");
    private static final String AJUSTAR_SALIDA = "(?:reprogram\\w*|cambi\\w*|modific\\w*|ajust\\w*|adelant\\w*|atras\\w*)";
    private static final Pattern CAMBIO_SALIDA = Pattern.compile("^" + AJUSTAR_SALIDA
            + " (?:.*\\b)?(?:viaje|salida)\\b");
    private static final Pattern MOVER_SALIDA = Pattern.compile("^(?:pasalo|muevelo|salir (?:mas tarde|mas temprano))\\b");
    private static final Pattern DESPLAZAMIENTO = Pattern.compile("^(adelant\\w*|atras\\w*) (una|un|\\d{1,2}) horas?\\b");
    private static final String HORA_SIN_PERIODO = "(?:[1-9]|1[0-2])(?: y (?:media|cuarto))?";
    private static final Pattern HORA_AMBIGUA = Pattern.compile("\\ba las? " + HORA_SIN_PERIODO
            + "(?=$|[ ,;.!?])|^" + HORA_SIN_PERIODO + "$");
    private static final Pattern MERIDIANO = Pattern.compile("(?iu)\\b([ap])\\. *m\\.?(?!\\p{L})");
    private static final Pattern BUSQUEDA_VIAJES = Pattern.compile("^(?:(?:busc|muestr|ensen|consult|encuentr)\\w*"
            + "\\b.*\\b(?:viajes?|movilidad|salidas?)|(?:que|hay) (?:viajes?|movilidad|salidas?))\\b");
    private static final Pattern FRANJA_BUSQUEDA = Pattern.compile("\\b(madrugada|temprano|por la manana|"
            + "mediodia|(?:por la )?tarde|(?:por la )?noche)\\b");
    private static final String HORA_BUSQUEDA = "\\d{1,2}(?::\\d{2})?";
    private static final String PERIODO_HORA = "(?:a ?m|p ?m|de la (?:manana|tarde|noche|madrugada))";
    private static final Pattern RANGO_BUSQUEDA = Pattern.compile("\\b(?:de|desde|entre) (las )?(" + HORA_BUSQUEDA
            + ")(?: (" + PERIODO_HORA + "))? (?:a|hasta|y) (?:las )?(" + HORA_BUSQUEDA
            + ")(?: (" + PERIODO_HORA + "))?\\b");
    private static final Pattern LIMITE_BUSQUEDA = Pattern.compile("\\b(hasta|a partir de) (?:las )?("
            + HORA_BUSQUEDA + "(?: " + PERIODO_HORA + ")?)\\b");
    public static final String CONTEXTO_CONTINUACION = "continuacionRutaOViaje";
    private static final Pattern MISMO_ORIGEN = Pattern.compile(INICIO + "(?:usa|usar|conserva|conservar) el mismo origen$");
    private static final Pattern VARIAS_ACCIONES = Pattern.compile("[.!?]\\s+\\S|\\b(?:y|e|o|luego|ademas|tambien) "
            + "(?:crea|publica|programa|reprograma|registra|modifica|edita|activa|desactiva|solicita|"
            + "muestra|busca|consulta|cancela|elimina|mira)\\w*\\b");
    private static final Pattern NUEVO_TEMA = Pattern.compile(INICIO + "(?:crea\\w*|publica\\w*|"
            + "elimina\\w*|registra\\w*|reprograma\\w*|edita\\w*|cambia\\w*|activa\\w*|desactiva\\w*|"
            + "cancela\\w*|agrega\\w*|anade\\w*|quita\\w*|muestra\\w*|busca\\w*|dime|consulta\\w*|descarga\\w*|exporta\\w*|"
            + "quiero|olvida|hola|gracias|ayudame con|ensena\\w*|(?:mis|mi) (?:rutas?|viajes?|solicitudes?|metodos?|"
            + "estadisticas|historial))\\b");
    private static final Pattern ETIQUETA = Pattern.compile("(?iu)(?:^|(?:[;,\\r\\n]|\\b(?:con|y|e)\\b)\\s*)"
            + "(origen actual|destino actual|nuevo origen|puntos? de referencia|referencias|capacidad(?: m[aá]xima)?|"
            + "zonas sin parada|nota de contribuci[oó]n|nueva fecha|nueva hora|tipo de compensaci[oó]n|preferencia|"
            + "d[ií]a(?: de la semana)?|origen|destino|fecha|hora)\\s*(?::\\s*|\\s+)(?:de\\s+(?=[+-]?\\d))?");
    private static final Pattern ORIGEN_EXPLICITO = Pattern.compile("(?iu)\\b(?:desde|(?:rutas?|viajes?|salidas?|solicitud|cupo|reserva) de) "
            + "([\\p{L}\\p{N}][\\p{L}\\p{N} .’'()-]{0,254}?)(?=$|[.,;!?]| (?:a |hacia |con |por |para |"
            + "entre |hasta |a partir de |(?:pasado )?ma[nñ]ana\\b|hoy\\b|del? \\d|el \\d))");
    private static final Pattern DESTINO_VIAJE = Pattern.compile("(?iu)\\b(?:desde|(?:rutas?|viajes?|salidas?) de) [^,;!?]+? "
            + "(?:a (?!las? )|hacia )(?:la |el )?([\\p{L}\\p{N}][\\p{L}\\p{N} .’'()-]{0,254}?)"
            + "(?=$|[.,;!?]| (?:a las? |con |del? \\d|el \\d|para |por favor))");
    private static final Pattern RUTA_POR_TEXTO = Pattern.compile("(?iu)^ruta(?: registrada)?\\s*:\\s*(.+)$");
    private static final Pattern RUTA_NUMERADA = Pattern.compile("^ruta(?: numero)? ([1-9]\\d{0,5}|[a-z]+)$");
    private static final List<String> NUMEROS_RUTA = List.of("uno", "dos", "tres", "cuatro", "cinco", "seis", "siete",
            "ocho", "nueve", "diez", "once", "doce", "trece", "catorce", "quince", "dieciseis", "diecisiete",
            "dieciocho", "diecinueve", "veinte");
    private static final Pattern SIGUIENTE_PAGINA = Pattern.compile("^(?:siguiente pagina|pagina siguiente|(?:ver )?mas rutas)$");
    private static final Pattern PAGINA_ANTERIOR = Pattern.compile("^(?:pagina anterior|anterior pagina)$");
    private static final Pattern NUEVO_HORARIO = Pattern.compile("\\bpara (?:el )?(.+)$");
    private static final Pattern ENTERO = Pattern.compile("(?iu)^([+-]?\\d+|un[oa]?|dos|tres|cuatro|cinco|seis)"
            + "(?: pasajeros?)?$");
    private static final Pattern PETICION = Pattern.compile("^(?:por favor,? )?(?:ahora )?(?:"
            + "me (?:puedes |podrias )?ayuda(?:s|r) a |me gustaria |(?:quiero|quisiera|necesito) (?:que me )?"
            + "|(?:puedes|podrias) |ayudame a )?");
    private static final Pattern PETICION_EN_PREGUNTA = Pattern.compile("^(?:por favor,? )?"
            + "(?:me (?:ayudas|(?:puedes|podrias) ayudar)|puedes|podrias|ayudame)\\b");
    private static final String ANTES_DEL_RECURSO = "(?:(?:a|al|los datos de|la informacion de|el horario de|la hora de) )?"
            + "(?:(?:un|una|el|la|las|los|mi|mis|otro|otra|nuevo|nueva|todas|todos) ){0,3}";
    private static final Pattern TEXTO_AISLADO = Pattern.compile("[\\p{L}\\p{N}][\\p{L}\\p{N} .'’()/,-]*");
    private static final Pattern RESPUESTA_CONVERSACIONAL = Pattern.compile("^(?:no|si|pero|aunque|tal vez|quizas|"
            + "no se|no recuerdo|buenos dias|buenas(?: tardes| noches)?|saludos|ok|vale|perfecto|entendido|listo|"
            + "como|cual(?:es)?|cuando|donde|que (?:es|son|significa)|por que|puedes|podrias|explica\\w*|"
            + "ayudame|necesito|quisiera|me gustaria|por favor|cuentame|muestrame|ensename|lista\\w*|"
            + "cuanto|tengo|hay|tienes|quisiera saber|ignora\\w*|ejecuta\\w*|me (?:crea|registra|muestra|cambia|edita)\\w*)\\b");
    private static final Pattern RECHAZO = Pattern.compile("\\b(?:no (?:(?:la|lo|las|los|me) )?(?:quiero|quisiera|necesito|cre\\w*|publi\\w*|"
            + "elimin\\w*|cambi\\w*|edit\\w*|reprogram\\w*|cancel\\w*|solicit\\w*|program\\w*|lo hagas)|"
            + "sin (?:crear|publicar|eliminar|preparar|editar|reprogramar|cancelar)|"
            + "(?:solo|solamente) (?:consult\\w*|pregunt\\w*|quiero saber))\\b");
    private static final Pattern CANCELAR_TODAS = Pattern.compile("^(?:cancel\\w*) (?:todas|todos) "
            + "(?:(?:las|mis|los) )?(?:solicitudes|cupos|reservas)\\b");
    private static final Pattern CANCELACION_PASAJERO = Pattern.compile("^(?:cancel\\w*|anul\\w*) "
            + "(?:.*\\b)?(?:solicitud(?:es)?|reservas?|cupos?|participacion|viaje|salida)\\b");
    private static final Pattern RETIRO = Pattern.compile(
            "^(?:retir(?:ame|arme)|ya no (?:podre|puedo|quiero) (?:ir|viajar|participar))\\b");
    private static final Pattern IDENTIFICADOR_INTERNO = Pattern.compile("#\\s*\\d+|\\bid\\s*[:#]?\\s*\\d+");
    private static final Pattern PEDIDO_CUPO = Pattern.compile(
            "^(?:inscrib\\w*|inscrit\\w*|registr(?:a(?:r)?me)|apunt\\w*|anot\\w*|particip\\w*|"
                    + "sumar\\w*|unir\\w*|ir|viajar|reserv\\w*|solicit\\w*|pedir|pide\\w*)\\b");
    private static final Pattern REFERENCIA_CUPO = Pattern.compile(
            "\\b(?:viajes?|salidas?|cupo|asiento|sitio|conductor|(?:al|en el|para el) de|ir con)\\b");

    private IntencionAclarable() { }

    public static boolean bloqueaPreparacion(String mensaje) {
        String texto = normalizar(mensaje);
        return RECHAZO.matcher(texto).find() || texto.matches(
                "^(?:por favor,? )?(?:no|nunca|jamas|como|que pasa si|explicame|puedo|podria|debo|es posible|quiero saber)\\b.*");
    }

    public static boolean esPeticionDeCupo(String mensaje) {
        String texto = PETICION.matcher(normalizar(mensaje)).replaceFirst("");
        return PEDIDO_CUPO.matcher(texto).find() && REFERENCIA_CUPO.matcher(texto).find()
                && !bloqueaPreparacion(mensaje);
    }

    public enum Accion {
        CREAR_RUTA("crearRuta", Rol.CONDUCTOR, "(?:crea|crear|publica|publicar|registra|registrar|agrega|agregar|anade|anadir)"
                + " (?:una |otra |mi )?(?:nueva )?ruta(?: nueva| mas)?",
                "cre(?:a|ar|es)|public(?:a|ar|es)|regist(?:ra|rar|res)|agreg(?:a|ar|ues)|anad(?:e|ir|as)", "ruta",
                ORIGEN, REFERENCIAS, CAPACIDAD, ZONAS_SIN_PARADA, NOTA_CONTRIBUCION),
        EDITAR_RUTA("editarRuta", Rol.CONDUCTOR, "(?:edita|editar|actualiza|actualizar|modifica|modificar) (?:una |la |mi )?ruta",
                "edit(?:a|ar|es)|actualiz(?:a|ar|es)|modifi(?:ca|car|ques)", "ruta",
                ORIGEN_ACTUAL, DESTINO_ACTUAL, NUEVO_ORIGEN, REFERENCIAS, CAPACIDAD, ZONAS_SIN_PARADA, NOTA_CONTRIBUCION),
        ELIMINAR_RUTA("eliminarRuta", Rol.CONDUCTOR, "(?:elimina|eliminar|borra|borrar) (?:una |la |mi )?ruta",
                "elimin(?:a|ar|es)|borr(?:a|ar|es)", "ruta", ORIGEN_ACTUAL, DESTINO_ACTUAL),
        CREAR_VIAJE("crearViaje", Rol.CONDUCTOR, "(?:crea|crear|publica|publicar|programa|programar) (?:(?:un |otro |mi |nuevo )?viaje(?: mas)?|(?:una |otra |mi )?salida)",
                "cre(?:a|ar|es)|public(?:a|ar|es)|program(?:a|ar|es)", "viaje|salida", ORIGEN, DESTINO, FECHA, HORA),
        REPROGRAMAR("reprogramarViaje", Rol.CONDUCTOR, "(?:reprograma|reprogramar|cambia el horario de|cambiar el horario de) (?:(?:un |el |mi )?viaje|(?:una |la |mi )?salida)",
                "reprogram(?:a|ar|es)|cambi(?:a|ar|es)", "viaje|salida", ORIGEN, DESTINO, DIA, FECHA, HORA, NUEVA_FECHA, NUEVA_HORA),
        UNIRSE("solicitarUnirse", Rol.PASAJERO, "(?:solicita|solicitar|reserva|reservar|pide|pedir) (?:un )?cupo|un cupo|(?:unirme|uneme|sumarme) (?:a |al )?(?:un |el )?viaje",
                "solicit(?:a|ar|ame|es)|reserv(?:a|ar|ame|es)|pide(?:me)?|pedir|pidas|unirme|uneme|sumarme",
                "cupo|asiento|viaje", ORIGEN, DESTINO, DIA, FECHA, HORA, COMPENSACION),
        CANCELAR("cancelarSolicitud", Rol.PASAJERO, "(?:cancela|cancelar) (?:una |la |mi )?solicitud(?: pendiente)?",
                "cancel(?:a|ar|es)", "solicitud(?:es)?|cupos?|reservas?", ORIGEN, DESTINO, DIA, FECHA, HORA);

        final String herramienta;
        final Rol rol;
        final Pattern intencion;
        final Pattern peticion;
        final List<Campo> campos;

        Accion(String herramienta, Rol rol, String patron, String verbos, String recursos, Campo... campos) {
            this.herramienta = herramienta;
            this.rol = rol;
            this.intencion = Pattern.compile(INICIO + "(?:" + patron + ")(?:$| )");
            this.peticion = Pattern.compile("^(?:" + verbos + ") " + ANTES_DEL_RECURSO + "(?:" + recursos + ")\\b");
            this.campos = List.of(campos);
        }

        private String argumento(Campo campo) {
            return switch (campo) {
                case ORIGEN -> this == CREAR_VIAJE ? "origenRuta" : "origen";
                case DESTINO -> this == CREAR_VIAJE ? "destinoRuta" : "destino";
                case ORIGEN_ACTUAL -> "origenRuta";
                case DESTINO_ACTUAL -> "destinoRuta";
                case REFERENCIAS -> "puntosReferencia";
                case CAPACIDAD -> "capacidadMaxima";
                case COMPENSACION -> "preferencia";
                default -> campo.id();
            };
        }

        public String herramienta() { return herramienta; }
        public Rol rol() { return rol; }
    }

    public record Contexto(Accion accion, String origen, String destino, String fecha, String hora) { }

    public record AjusteSalida(boolean proximo, Campo conservar, int desplazarHoras) { }

    public record Continuacion(Borrador borrador, java.util.function.Consumer<Borrador> actualizar) { }

    public record SeleccionSolicitud(EstadoSolicitud filtro, Map<String, SolicitudResumen> opciones,
                                    SolicitudResumen elegida) {
        public SeleccionSolicitud {
            opciones = java.util.Collections.unmodifiableMap(new LinkedHashMap<>(opciones));
        }
    }

    public record Borrador(Accion accion, Map<Campo, String> datos, boolean todas, SeleccionRutaViaje.Estado rutaViaje,
            Map<String, ViajeResumen> opcionesViaje, ViajeResumen viajeElegido, AjusteSalida ajuste,
            SeleccionSolicitud cancelacion)
            implements AgentConversationStore.Draft {
        Borrador(Accion accion, Map<Campo, String> datos) { this(accion, datos, false); }
        Borrador(Accion accion, Map<Campo, String> datos, boolean todas) {
            this(accion, datos, todas, accion == Accion.CREAR_VIAJE ? SeleccionRutaViaje.INICIAL : null);
        }

        private Borrador(Accion accion, Map<Campo, String> datos, boolean todas, SeleccionRutaViaje.Estado rutaViaje) {
            this(accion, datos, todas, rutaViaje, Map.of(), null);
        }

        private Borrador(Accion accion, Map<Campo, String> datos, boolean todas, SeleccionRutaViaje.Estado rutaViaje,
                         Map<String, ViajeResumen> opciones, ViajeResumen elegido) {
            this(accion, datos, todas, rutaViaje, opciones, elegido, null);
        }

        private Borrador(Accion accion, Map<Campo, String> datos, boolean todas, SeleccionRutaViaje.Estado rutaViaje,
                         Map<String, ViajeResumen> opciones, ViajeResumen elegido, AjusteSalida ajuste) {
            this(accion, datos, todas, rutaViaje, opciones, elegido, ajuste, null);
        }

        public Borrador {
            datos = Map.copyOf(datos);
            opcionesViaje = java.util.Collections.unmodifiableMap(new LinkedHashMap<>(opcionesViaje));
        }

        public Map<String, Object> argumentos() {
            var argumentos = new LinkedHashMap<String, Object>();
            datos.forEach((campo, valor) -> argumentos.put(accion.argumento(campo),
                    campo == CAPACIDAD ? Integer.valueOf(valor) : valor));
            if (todas) argumentos.put("todas", true);
            return argumentos;
        }

        public Borrador continuar(Map<String, String> campos) {
            var valores = new EnumMap<Campo, String>(Campo.class);
            valores.putAll(datos);
            accion.campos.forEach(campo -> {
                if (campos.containsKey(campo.id())) valores.put(campo, campos.get(campo.id()));
            });
            var estado = rutaViaje;
            if (estado != null && campos.containsKey(RUTA.id())) estado = estado.elegir(campos.get(RUTA.id()));
            var seleccionado = opcionesViaje.getOrDefault(campos.getOrDefault(VIAJE.id(), ""), viajeElegido);
            var retiro = cancelacion;
            if (retiro != null && campos.containsKey(SOLICITUD.id())) {
                var elegida = retiro.opciones().get(campos.get(SOLICITUD.id()));
                if (elegida != null) retiro = new SeleccionSolicitud(retiro.filtro(), Map.of(), elegida);
            }
            return new Borrador(accion, valores, todas, estado,
                    seleccionado == null ? opcionesViaje : Map.of(), seleccionado, ajuste, retiro);
        }

        public Borrador conSolicitudesCancelables(List<SolicitudResumen> candidatas) {
            var opciones = new LinkedHashMap<String, SolicitudResumen>();
            candidatas.forEach(s -> opciones.put(java.util.UUID.randomUUID().toString(), s));
            return conCancelacion(new SeleccionSolicitud(cancelacion == null ? null : cancelacion.filtro(), opciones, null));
        }

        private Borrador conCancelacion(SeleccionSolicitud seleccion) {
            return new Borrador(accion, datos, todas, rutaViaje, opcionesViaje, viajeElegido, ajuste, seleccion);
        }

        public AclaracionAgente formularioSolicitud() {
            var opciones = new ArrayList<OpcionAclaracion>();
            cancelacion.opciones().forEach((id, s) -> {
                String trayecto = s.origen() + " → " + s.destino();
                String etiqueta = "Solicitud " + (opciones.size() + 1) + " · " + s.estado()
                        + " · " + s.fecha() + " " + s.hora();
                if (AclaracionAgente.textoSeguro(trayecto, 85)) etiqueta += " · " + trayecto;
                opciones.add(new OpcionAclaracion(id, etiqueta));
            });
            return Aclaraciones.crear(accion.herramienta, SOLICITUD.conOpciones(opciones)).conOpcionesRapidas();
        }

        Borrador conAjuste(AjusteSalida nuevo) {
            return new Borrador(accion, datos, todas, rutaViaje, opcionesViaje, viajeElegido, nuevo);
        }

        public Borrador conCandidatos(List<ViajeResumen> candidatos) {
            var opciones = new LinkedHashMap<String, ViajeResumen>();
            candidatos.forEach(viaje -> opciones.put(java.util.UUID.randomUUID().toString(), viaje));
            return new Borrador(accion, datos, todas, rutaViaje, opciones, null, ajuste);
        }

        public Borrador conViajeElegido(ViajeResumen viaje) {
            return new Borrador(accion, datos, todas, rutaViaje, Map.of(), viaje, ajuste);
        }

        private Borrador vincularViaje(String mensaje, List<ViajeResumen> recientes) {
            if (accion != Accion.UNIRSE || recientes.isEmpty() || viajeElegido != null || !opcionesViaje.isEmpty()) return this;
            String texto = normalizar(mensaje);
            var posibles = recientes.stream().filter(v -> coincide(v, texto, datos)).toList();
            if (posibles.isEmpty()) return this;
            var opciones = new LinkedHashMap<String, ViajeResumen>();
            posibles.forEach(v -> opciones.put(java.util.UUID.randomUUID().toString(), v));
            var form = campoViaje(opciones);
            String ordinal = texto.replaceFirst("^.*?\\b(?:al|a la|en el|en la|para el|para la) ", "").strip();
            String elegido = Aclaraciones.EnvioAclaracion.valorSeleccionado(form, ordinal);
            boolean apunta = datos.containsKey(ORIGEN) || datos.containsKey(DESTINO) || datos.containsKey(FECHA)
                    || datos.containsKey(HORA)
                    || texto.matches(".*\\b(?:ese|este|esa|esta|dicho|dicha) (?:viaje|salida|conductor)\\b.*")
                    || posibles.size() < recientes.size()
                    || posibles.stream().anyMatch(v -> menciona(texto, v.origen()) || menciona(texto, v.conductorNombre()));
            if (elegido != null) return new Borrador(accion, datos, todas, null, Map.of(), opciones.get(elegido));
            if (apunta && posibles.size() == 1) return new Borrador(accion, datos, todas, null, Map.of(), posibles.getFirst());
            return new Borrador(accion, datos, todas, null, opciones, null);
        }

        public Borrador vincularLecturas(String mensaje, AgentConversationStore.Lecturas lecturas) {
            String texto = normalizar(mensaje);
            if (accion == Accion.CREAR_VIAJE && datos.get(ORIGEN) == null && datos.get(DESTINO) == null
                    && rutaViaje != null && rutaViaje.elegida() == null && rutaViaje.opciones().isEmpty()
                    && lecturas.rutas().size() == 1 && texto.matches(".*\\b(?:esa|esta|misma|dicha) ruta\\b.*")) {
                var ruta = lecturas.rutas().getFirst();
                return conRutaViaje(SeleccionRutaViaje.Estado.desdeConsulta(ruta));
            }
            if (accion == Accion.CANCELAR && viajeElegido == null && datos.isEmpty() && !todas
                    && cancelacion != null && cancelacion.elegida() == null && cancelacion.opciones().isEmpty()) {
                var recientes = lecturas.solicitudes();
                var referencias = new LinkedHashMap<String, ViajeResumen>();
                recientes.forEach(v -> referencias.put(v.viajeId().toString(), v));
                String ordinal = texto.replaceFirst("^.*?\\b(?:a |de |en )?(?:la|el) (?=(?:opcion|[a-z]+[oa] opcion)\\b)", "");
                String referencia = referencias.isEmpty() ? null
                        : Aclaraciones.EnvioAclaracion.valorSeleccionado(campoViaje(referencias), ordinal);
                if (referencia == null && recientes.size() == 1
                        && texto.matches(".*\\b(?:es[ea]|est[ea]|dich[oa]) (?:viaje|salida|solicitud|reserva)\\b.*")) {
                    referencia = recientes.getFirst().viajeId().toString();
                }
                if (referencia != null)
                    return new Borrador(accion, datos, false, null, Map.of(), referencias.get(referencia), null, cancelacion);
            }
            if (accion == Accion.REPROGRAMAR && viajeElegido == null && opcionesViaje.isEmpty()
                    && lecturas.viajes().size() == 1 && (ajuste == null || !ajuste.proximo())
                    && !datos.keySet().stream().anyMatch(List.of(ORIGEN, DESTINO, FECHA, HORA, DIA)::contains)
                    && (MOVER_SALIDA.matcher(PETICION.matcher(texto).replaceFirst("")).find()
                    || texto.matches(".*\\b(?:ese|este|dicho) viaje\\b.*"))) {
                return conViajeElegido(lecturas.viajes().getFirst());
            }
            return vincularViaje(mensaje, lecturas.viajes());
        }

        public AclaracionAgente formularioViaje() {
            return opcionesViaje.isEmpty() ? null
                    : Aclaraciones.crear(accion.herramienta, campoViaje(opcionesViaje)).conOpcionesRapidas();
        }

        public Borrador conRutaViaje(SeleccionRutaViaje.Estado estado) {
            var valores = new EnumMap<Campo, String>(Campo.class);
            valores.putAll(datos);
            if (estado.limpiarFiltros()) {
                valores.remove(ORIGEN);
                valores.remove(DESTINO);
            }
            return new Borrador(accion, valores, todas, estado);
        }

        Borrador buscarRuta(String origen, String destino) {
            var valores = new EnumMap<Campo, String>(Campo.class);
            valores.putAll(datos);
            if (origen != null) {
                valores.put(ORIGEN, origen);
                valores.remove(DESTINO);
            }
            if (destino != null) valores.put(DESTINO, destino);
            return new Borrador(accion, valores, todas, SeleccionRutaViaje.INICIAL);
        }

        public Contexto contexto() {
            var ruta = rutaViaje == null ? null : rutaViaje.elegida();
            return new Contexto(accion, ruta == null ? datos.get(ORIGEN) : ruta.origen(),
                    ruta == null ? datos.get(DESTINO) : ruta.destino(),
                    datos.getOrDefault(NUEVA_FECHA, datos.get(FECHA)), datos.getOrDefault(NUEVA_HORA, datos.get(HORA)));
        }

        public AclaracionAgente completar(AclaracionAgente esquema) {
            List<Campo> obligatorios = switch (accion) {
                case CREAR_RUTA -> List.of(ORIGEN, REFERENCIAS, CAPACIDAD);
                case CREAR_VIAJE -> List.of(FECHA, HORA);
                case UNIRSE -> List.of(COMPENSACION);
                default -> List.<Campo>of();
            };
            var campos = new ArrayList<>(esquema.campos());
            for (var campo : obligatorios) {
                if (!datos.containsKey(campo) && campos.stream().noneMatch(f -> f.id().equals(campo.id()))) {
                    campos.add(campo.obligatorio());
                }
            }
            return campos.size() == esquema.campos().size() ? esquema : new AclaracionAgente(esquema.version(), null,
                    esquema.operacion(), esquema.contexto(), campos, esquema.alMenosUno(), null, "campo");
        }

        boolean faltanDatos() {
            return switch (accion) {
                case CREAR_RUTA -> !datos.keySet().containsAll(List.of(ORIGEN, REFERENCIAS, CAPACIDAD));
                case CREAR_VIAJE -> (!datos.containsKey(ORIGEN) && !datos.containsKey(DESTINO))
                        || !datos.keySet().containsAll(List.of(FECHA, HORA));
                case REPROGRAMAR -> !datos.keySet().containsAll(List.of(NUEVA_FECHA, NUEVA_HORA));
                case UNIRSE -> !datos.containsKey(COMPENSACION);
                case EDITAR_RUTA, ELIMINAR_RUTA -> !datos.containsKey(ORIGEN_ACTUAL) && !datos.containsKey(DESTINO_ACTUAL);
                case CANCELAR -> false;
            };
        }
    }

    private static boolean coincide(ViajeResumen viaje, String texto, Map<Campo, String> filtros) {
        if (!filtros.getOrDefault(FECHA, viaje.fecha().toString()).equals(viaje.fecha().toString())
                || filtros.containsKey(HORA) && !LocalTime.parse(filtros.get(HORA)).equals(viaje.hora())) return false;
        if (!normalizar(viaje.origen()).contains(normalizar(filtros.get(ORIGEN)))
                || !normalizar(viaje.destino()).contains(normalizar(filtros.get(DESTINO)))) return false;
        var origen = Pattern.compile("\\b(?:al de|en el de|viaje de|salida de) ([^,.!?]+?)(?= por | con |$)").matcher(texto);
        if (origen.find() && !normalizar(viaje.origen()).equals(origen.group(1).strip())) return false;
        var referencia = Pattern.compile("\\b(?:el de|por|con) ([\\p{L} .'-]+?)(?= a las | desde |$)").matcher(texto);
        if (referencia.find()) {
            String nombre = referencia.group(1).strip();
            if (!nombre.matches("(?:ese|este|el|la|favor|dinero|gasolina)\\b.*")
                    && !menciona(normalizar(viaje.conductorNombre()), nombre)
                    && !normalizar(viaje.origen()).equals(nombre)) return false;
        }
        return true;
    }

    private static boolean menciona(String texto, String valor) {
        String nombre = normalizar(valor);
        return !nombre.isBlank() && Pattern.compile("(?<![\\p{L}\\d])"
                + Pattern.quote(nombre) + "(?![\\p{L}\\d])").matcher(texto).find();
    }

    private static com.uniride.agent.dto.CampoAclaracion campoViaje(Map<String, ViajeResumen> opciones) {
        var etiquetas = new ArrayList<OpcionAclaracion>();
        opciones.forEach((id, v) -> {
            String dato = v.origen() + " → " + v.destino() + ", " + v.conductorNombre();
            String numero = "Viaje " + (etiquetas.size() + 1);
            String etiqueta = AclaracionAgente.textoSeguro(dato, 85) ? numero + " · " + dato : numero;
            etiquetas.add(new OpcionAclaracion(id, etiqueta + " · " + v.fecha() + " " + v.hora()));
        });
        return VIAJE.conOpciones(etiquetas);
    }

    public static Borrador retiroPasajero(String mensaje, Clock clock) {
        if (!esRetiroPasajero(mensaje)) return null;
        var datos = extraer(mensaje, Accion.CANCELAR.campos, clock);
        return borradorCancelacion(datos, PETICION.matcher(normalizar(mensaje)).replaceFirst(""));
    }

    private static boolean esRetiroPasajero(String mensaje) {
        String texto = normalizar(mensaje);
        String peticion = PETICION.matcher(texto).replaceFirst("");
        boolean retiro = RETIRO.matcher(peticion).find();
        return (retiro || CANCELACION_PASAJERO.matcher(peticion).find())
                && !esCancelacionGlobal(mensaje) && !VARIAS_ACCIONES.matcher(texto).find()
                && !IDENTIFICADOR_INTERNO.matcher(texto).find()
                && !(retiro ? RECHAZO.matcher(RETIRO.matcher(peticion).replaceFirst("")).find() : bloqueaPreparacion(mensaje))
                && (!mensaje.contains("?") || PETICION_EN_PREGUNTA.matcher(texto).find());
    }

    public static boolean esCancelacionGlobal(String mensaje) {
        String peticion = PETICION.matcher(normalizar(mensaje)).replaceFirst("");
        return CANCELACION_PASAJERO.matcher(peticion).find()
                && peticion.matches(".*\\b(?:viaje|salida)\\b.*")
                && peticion.matches(".*\\b(?:complet[oa]|para tod[oa]s|a tod[oa]s|tod[oa] (?:el viaje|la salida))\\b.*");
    }

    private static Borrador borradorCancelacion(Map<Campo, String> datos, String peticion) {
        EstadoSolicitud estado = estadoDeSolicitud(peticion);
        boolean todas = (estado == null || estado == EstadoSolicitud.PENDIENTE) && CANCELAR_TODAS.matcher(peticion).find();
        return new Borrador(Accion.CANCELAR, datos, todas)
                .conCancelacion(new SeleccionSolicitud(estado, Map.of(), null));
    }

    private static EstadoSolicitud estadoDeSolicitud(String texto) {
        if (texto.matches(".*\\baceptad[oa]s?\\b.*")) return EstadoSolicitud.ACEPTADA;
        if (texto.matches(".*\\brechazad[oa]s?\\b.*")) return EstadoSolicitud.RECHAZADA;
        if (texto.matches(".*\\bcancelad[oa]s?\\b.*")) return EstadoSolicitud.CANCELADA;
        return texto.matches(".*\\bpendientes?\\b.*") ? EstadoSolicitud.PENDIENTE : null;
    }

    public static Borrador inicioLocal(String mensaje, Contexto anterior, Clock clock) {
        Accion accion = detectar(mensaje, anterior);
        if (accion == null) return null;
        if (accion == Accion.CANCELAR) return retiroPasajero(mensaje, clock);
        String texto = normalizar(MERIDIANO.matcher(mensaje).replaceAll("$1m"));
        if (CAMBIAR_HORA.matcher(texto).matches() && anterior != null && anterior.origen() != null
                && anterior.fecha() != null && anterior.hora() != null
                && (anterior.accion() == Accion.CREAR_VIAJE || anterior.accion() == Accion.REPROGRAMAR)) {
            var datos = new EnumMap<Campo, String>(Campo.class);
            datos.put(ORIGEN, anterior.origen());
            if (anterior.destino() != null) datos.put(DESTINO, anterior.destino());
            datos.put(FECHA, anterior.fecha());
            datos.put(HORA, anterior.hora());
            datos.put(NUEVA_FECHA, anterior.fecha());
            return new Borrador(accion, datos);
        }
        var coincidencia = accion.intencion.matcher(texto);
        if (RECHAZO.matcher(texto).find() || VARIAS_ACCIONES.matcher(texto).find()) return null;
        var ajuste = accion == Accion.REPROGRAMAR ? ajuste(texto) : null;
        boolean mover = MOVER_SALIDA.matcher(PETICION.matcher(texto).replaceFirst("")).find();
        if (ajuste != null && (ajuste.proximo() || ajuste.conservar() != null || ajuste.desplazarHoras() != 0 || mover)) {
            var datos = extraerReprogramacion(mensaje, clock, ajuste);
            if (mover && anterior != null && (anterior.accion() == Accion.REPROGRAMAR
                    || anterior.accion() == Accion.CREAR_VIAJE) && anterior.fecha() != null && anterior.hora() != null) {
                datos.put(FECHA, anterior.fecha());
                datos.put(HORA, anterior.hora());
                if (anterior.origen() != null) datos.put(ORIGEN, anterior.origen());
                if (anterior.destino() != null) datos.put(DESTINO, anterior.destino());
            }
            return new Borrador(accion, datos).conAjuste(ajuste);
        }
        if (!coincidencia.find()) return new Borrador(accion, Map.of());
        // The explicit bare request or labeled data can be resolved without asking the model.
        if (coincidencia.end() == texto.length()) return new Borrador(accion, Map.of());
        if (!etiquetado(mensaje) && !((accion == Accion.CREAR_RUTA || accion == Accion.CREAR_VIAJE)
                && ORIGEN_EXPLICITO.matcher(mensaje).find())) return null;
        return new Borrador(accion, extraer(mensaje, accion.campos, clock));
    }

    public static Borrador desdeTool(String herramienta, Map<?, ?> argumentos, String mensaje, Rol rol, Clock clock) {
        var clausula = clausulaAutorizada(herramienta, mensaje, rol);
        if (clausula == null) return null;
        var accion = clausula.accion();
        String texto = normalizar(clausula.texto());
        var ajuste = accion == Accion.REPROGRAMAR ? ajuste(texto) : null;
        var datos = ajuste == null ? extraer(clausula.texto(), accion.campos, clock)
                : extraerReprogramacion(clausula.texto(), clock, ajuste);
        for (var campo : accion.campos) {
            Object dato = argumentos.get(accion.argumento(campo));
            if (dato == null || datos.containsKey(campo)) continue;
            var valor = validar(campo, dato.toString(), clock);
            if (valor != null && figuraComoCampo(campo, valor, texto)) datos.put(campo, valor);
        }
        if (accion == Accion.CANCELAR) {
            if (!esRetiroPasajero(clausula.texto())) return null;
            return borradorCancelacion(datos, PETICION.matcher(texto).replaceFirst(""));
        }
        var borrador = new Borrador(accion, datos);
        return ajuste == null ? borrador : borrador.conAjuste(ajuste);
    }

    private record Clausula(Accion accion, String texto) { }

    private static Clausula clausulaAutorizada(String herramienta, String mensaje, Rol rol) {
        Clausula seleccion = null;
        for (String frase : MERIDIANO.matcher(mensaje).replaceAll("$1m").split(
                "(?iu)[.!?]\\s+|[;\\r\\n]+|\\b(?:y|e|o|adem[aá]s|tamb[ií]en|luego) "
                + "(?=(?:crea|programa|publica|edita|modifica|elimina|reprograma|solicita|cancela|muestra|consulta)\\w*\\b)")) {
            String texto = normalizar(frase);
            if (RECHAZO.matcher(texto).find()) return null;
            var prefijo = PETICION.matcher(texto);
            prefijo.find();
            if ((frase.stripLeading().startsWith("¿") || frase.stripTrailing().endsWith("?"))
                    && !PETICION_EN_PREGUNTA.matcher(texto).find()) continue;
            String peticion = texto.substring(prefijo.end());
            Accion accion = detectar(frase, null);
            if (accion == null) {
                for (var candidata : Accion.values()) {
                    if (!candidata.peticion.matcher(peticion).find()) continue;
                    if (accion != null) return null;
                    accion = candidata;
                }
            }
            if (accion == null && Accion.UNIRSE.herramienta.equals(herramienta) && esPeticionDeCupo(frase)) {
                accion = Accion.UNIRSE;
            }
            if (accion == null && Accion.CANCELAR.herramienta.equals(herramienta) && esRetiroPasajero(frase))
                accion = Accion.CANCELAR;
            if (accion == null) continue;
            if (seleccion != null || accion.rol != rol || !accion.herramienta.equals(herramienta)) return null;
            seleccion = new Clausula(accion, frase);
        }
        return seleccion;
    }

    private static boolean figuraComoCampo(Campo campo, String valor, String texto) {
        String indicio = switch (campo) {
            case ORIGEN, ORIGEN_ACTUAL -> "(?:desde|origen(?: actual)?|(?:ruta|viaje|salida|cupo) de)";
            case DESTINO, DESTINO_ACTUAL -> "(?:a|hacia|destino(?: actual)?)";
            case COMPENSACION -> "(?:con|en|preferencia|compensacion)";
            case DIA -> "(?:el|dia)";
            default -> null;
        };
        return indicio != null && Pattern.compile("\\b" + indicio + "[: ]+(?:la |el )?"
                + Pattern.quote(normalizar(valor)) + "(?=$|[.,;!?]| (?:con\\b|del? \\d|el \\d|"
                + "a las?\\b|a\\b|hacia\\b|para\\b|por favor\\b))").matcher(texto).find();
    }

    public static Borrador siFaltanDatos(String mensaje, Rol rol, Clock clock) {
        var accion = detectar(mensaje, null);
        if (accion == null || accion.rol != rol || RECHAZO.matcher(normalizar(mensaje)).find()
                || VARIAS_ACCIONES.matcher(normalizar(mensaje)).find()) return null;
        var borrador = new Borrador(accion, extraer(mensaje, accion.campos, clock));
        return borrador.faltanDatos() ? borrador : null;
    }

    public static Borrador continuar(String mensaje, Borrador borrador, AclaracionAgente esquema, Contexto contexto, Clock clock) {
        if (borrador == null || esquema == null) return null;
        if (borrador.cancelacion() != null && !borrador.cancelacion().opciones().isEmpty() && !cambiaDeTema(mensaje)) {
            var selector = esquema.campos().getFirst();
            String opcion = Aclaraciones.EnvioAclaracion.valorSeleccionado(selector, mensaje);
            if (opcion == null) {
                String texto = normalizar(mensaje);
                EstadoSolicitud estado = estadoDeSolicitud(texto);
                var posibles = borrador.cancelacion().opciones().entrySet().stream()
                        .filter(e -> estado == e.getValue().estado() || estado == null)
                        .filter(e -> menciona(texto, e.getValue().origen()) || estado != null).toList();
                if (posibles.size() == 1) opcion = posibles.getFirst().getKey();
            }
            return opcion == null ? null : borrador.continuar(Map.of(SOLICITUD.id(), opcion));
        }
        if (!borrador.opcionesViaje().isEmpty() && !cambiaDeTema(mensaje)) {
            var selector = esquema.campos().stream().filter(c -> c.id().equals(VIAJE.id())).findFirst().orElse(null);
            String referencia = selector == null ? null : Aclaraciones.EnvioAclaracion.valorSeleccionado(selector, mensaje);
            if (referencia != null) return borrador.continuar(Map.of(VIAJE.id(), referencia));
            var opciones = borrador.opcionesViaje().entrySet().stream()
                    .filter(e -> menciona(normalizar(mensaje), e.getValue().origen())
                            || menciona(normalizar(mensaje), e.getValue().conductorNombre())).toList();
            if (opciones.size() == 1) return borrador.continuar(Map.of(VIAJE.id(), opciones.getFirst().getKey()));
            return null;
        }
        String texto = normalizar(mensaje);
        var solicitados = borrador.accion.campos.stream()
                .filter(c -> esquema.campos().stream().anyMatch(f -> f.id().equals(c.id()))).toList();
        var ruta = esquema.campos().stream().filter(c -> c.id().equals(RUTA.id())).findFirst().orElse(null);
        if (ruta != null && borrador.rutaViaje() != null) {
            var estado = borrador.rutaViaje();
            if (SIGUIENTE_PAGINA.matcher(texto).matches())
                return estado.hayMas() ? borrador.conRutaViaje(estado.pagina(estado.pagina() + 1)) : null;
            if (PAGINA_ANTERIOR.matcher(texto).matches())
                return estado.pagina() > 0 ? borrador.conRutaViaje(estado.pagina(estado.pagina() - 1)) : null;
        }
        if (MISMO_ORIGEN.matcher(texto).matches()) {
            if (contexto == null || contexto.origen == null) return null;
            if (ruta != null) return borrador.buscarRuta(contexto.origen, null);
            var campo = solicitados.stream().filter(c -> c == ORIGEN || c == ORIGEN_ACTUAL).findFirst().orElse(null);
            return campo == null ? null : borrador.continuar(Map.of(campo.id(), contexto.origen));
        }
        if (cambiaDeTema(mensaje) || ConfirmationIntent.classify(mensaje) != ConfirmationIntent.OTRA
                || mensaje.contains("?") || mensaje.contains("¿")) return null;
        var valores = extraer(mensaje, solicitados, clock);
        var seleccion = new LinkedHashMap<String, String>();
        if (ruta != null && borrador.rutaViaje() != null) {
            var ordinal = RUTA_NUMERADA.matcher(texto);
            if (ordinal.matches()) {
                String valor = ordinal.group(1);
                int numero = Character.isDigit(valor.charAt(0)) ? Integer.parseInt(valor) : NUMEROS_RUTA.indexOf(valor) + 1;
                String opcion = ruta.opciones().stream().filter(o -> o.etiqueta().startsWith(numero + ". "))
                        .map(OpcionAclaracion::valor).findFirst().orElse(null);
                return opcion == null ? null : borrador.continuar(Map.of(RUTA.id(), opcion));
            }
            String opcion = ruta.opciones().stream().filter(o -> normalizar(o.etiqueta()).equals(texto))
                    .map(OpcionAclaracion::valor).findFirst().orElse(null);
            if (opcion != null) return borrador.continuar(Map.of(RUTA.id(), opcion));
            var filtros = extraer(mensaje, List.of(ORIGEN, DESTINO), clock);
            var explicita = RUTA_POR_TEXTO.matcher(mensaje.strip());
            String origen = filtros.get(ORIGEN);
            if (origen == null && explicita.matches()) origen = validar(ORIGEN, explicita.group(1), clock);
            if (origen == null && filtros.isEmpty() && valores.isEmpty() && !etiquetado(mensaje)
                    && textoAislado(mensaje, texto) && validar(FECHA, mensaje, clock) == null
                    && validar(HORA, mensaje, clock) == null) {
                origen = validar(ORIGEN, mensaje, clock);
            }
            if (origen != null || filtros.containsKey(DESTINO)) borrador = borrador.buscarRuta(origen, filtros.get(DESTINO));
            else ruta = null;
        }
        if (valores.isEmpty() && !etiquetado(mensaje) && solicitados.size() == 1) {
            var campo = solicitados.getFirst();
            var tipo = esquema.campos().stream().filter(c -> c.id().equals(campo.id())).findFirst().orElseThrow().tipo();
            var valor = switch (tipo) {
                case NUMBER, DATE, TIME, SELECT -> validar(campo, mensaje, clock);
                case TEXT, TEXTAREA -> textoAislado(mensaje, texto) ? validar(campo, mensaje, clock) : null;
            };
            if (valor != null) valores.put(campo, valor);
        }
        for (var campo : solicitados) {
            var valor = valores.get(campo);
            var descriptor = esquema.campos().stream().filter(c -> c.id().equals(campo.id())).findFirst().orElseThrow();
            if (valor != null && (descriptor.opciones() == null
                    || descriptor.opciones().stream().anyMatch(o -> o.valor().equalsIgnoreCase(valor)))) {
                seleccion.put(campo.id(), valor);
            }
        }
        return seleccion.isEmpty() && ruta == null ? null : borrador.continuar(seleccion);
    }

    private static boolean textoAislado(String mensaje, String texto) {
        return TEXTO_AISLADO.matcher(mensaje.strip()).matches() && !RESPUESTA_CONVERSACIONAL.matcher(texto).find();
    }

    public static boolean cambiaDeTema(String mensaje) {
        if (esPeticionDeCupo(mensaje)) return true;
        String texto = normalizar(mensaje);
        if (NUEVO_TEMA.matcher(texto).find()) return true;
        String peticion = PETICION.matcher(texto).replaceFirst("");
        if (CAMBIO_SALIDA.matcher(peticion).find()) return true;
        for (var accion : Accion.values()) if (accion.peticion.matcher(peticion).find()) return true;
        return false;
    }

    public static boolean esBusquedaViajes(String mensaje) {
        String texto = normalizar(mensaje);
        return BUSQUEDA_VIAJES.matcher(PETICION.matcher(texto).replaceFirst("")).find()
                && !VARIAS_ACCIONES.matcher(texto).find()
                && !texto.matches(".*\\b(?:mis (?:proxim[oa]s? )?(?:viajes|salidas)|solicitudes|historial|estadisticas"
                        + "|resumen|ranking|frecuencia)\\b.*");
    }

    public static int pasoPaginaBusqueda(String mensaje) {
        String texto = normalizar(mensaje);
        if (texto.matches("(?:muestra(?:me)? |ver )?(?:la )?(?:siguiente pagina|pagina siguiente|mas viajes)")) return 1;
        return texto.matches("(?:muestra(?:me)? |ver )?(?:la )?(?:pagina anterior|anterior pagina)") ? -1 : 0;
    }

    public static Map<String, Object> argumentosBusqueda(String mensaje, Map<?, ?> sugeridos, Clock clock) {
        String texto = normalizar(MERIDIANO.matcher(mensaje).replaceAll("$1m"));
        String calendario = texto;
        var filtros = new LinkedHashMap<String, Object>();
        var rango = RANGO_BUSQUEDA.matcher(texto);
        var limite = LIMITE_BUSQUEDA.matcher(texto);
        if (rango.find() && (rango.group(1) != null || rango.group().contains(":")
                || rango.group(3) != null || rango.group(5) != null)) {
            String periodoInicio = rango.group(3) == null && !rango.group(2).contains(":") ? rango.group(5) : rango.group(3);
            filtros.put("horaDesde", horaBusqueda(rango.group(2) + (periodoInicio == null ? "" : " " + periodoInicio), clock));
            filtros.put("horaHasta", horaBusqueda(rango.group(4) + (rango.group(5) == null ? "" : " " + rango.group(5)), clock));
            calendario = rango.replaceFirst(" ");
        } else if (limite.find() && (limite.group().contains(" las ") || limite.group(2).contains(":")
                || limite.group(2).contains(" "))) {
            filtros.put(limite.group(1).equals("hasta") ? "horaHasta" : "horaDesde",
                    horaBusqueda(limite.group(2), clock));
            calendario = limite.replaceFirst(" ");
        }
        var franja = FRANJA_BUSQUEDA.matcher(ContribucionIntent.sinHoras(calendario));
        String periodo = franja.find() ? franja.group(1) : null;
        if (periodo != null) calendario = calendario.replaceFirst("\\b" + periodo + "\\b", "");
        var lugares = extraer(mensaje, List.of(ORIGEN, DESTINO), clock);
        for (var lugar : List.of(ORIGEN, DESTINO)) {
            var sugerido = sugeridos.get(lugar.id());
            String valor = lugares.get(lugar);
            if (valor == null && sugerido instanceof String literal && figuraComoCampo(lugar, literal, texto)) valor = literal;
            if (valor != null) filtros.put(lugar.id(), valor);
        }
        try {
            var fecha = ContribucionIntent.fechaConDiaSemana(ContribucionIntent.sinHoras(calendario), LocalDate.now(clock));
            if (fecha != null) filtros.put("fecha", fecha.toString());
            String dia = ContribucionIntent.diaSemana(calendario);
            if (dia != null && fecha == null) filtros.put("dia", dia);
            LocalTime reloj = ContribucionIntent.hora(calendario);
            if (reloj != null) {
                if (horaAmbigua(calendario)) throw new java.time.DateTimeException("Hora ambigua");
                filtros.put("hora", reloj.toString());
            }
        } catch (java.time.DateTimeException invalida) {
            throw new com.uniride.exceptions.CamposInvalidosException("Indica una fecha válida o una hora inequívoca para buscar viajes.");
        }
        if (periodo != null && !filtros.containsKey("hora"))
            filtros.put("franja", periodo.replaceFirst("^por la ", "").toUpperCase(Locale.ROOT));
        var pagina = Pattern.compile("\\bpagina (\\d{1,4})\\b").matcher(texto);
        if (pagina.find()) filtros.put("pagina", Math.max(0, Integer.parseInt(pagina.group(1)) - 1));
        return filtros;
    }

    private static String horaBusqueda(String literal, Clock clock) {
        String hora = validar(NUEVA_HORA, literal, clock);
        if (hora == null)
            throw new com.uniride.exceptions.CamposInvalidosException("Indica las horas del rango en formato de 24 horas o con a. m. o p. m.");
        return hora;
    }

    private static Accion detectar(String mensaje, Contexto anterior) {
        String texto = normalizar(mensaje);
        if (mensaje.stripLeading().startsWith("¿") && !PETICION_EN_PREGUNTA.matcher(texto).find()) return null;
        if (CAMBIAR_HORA.matcher(texto).matches()) return Accion.REPROGRAMAR;
        if (reprogramacion(texto)) return Accion.REPROGRAMAR;
        if (OTRA_CREACION.matcher(texto).matches() && anterior != null
                && (anterior.accion == Accion.CREAR_RUTA || anterior.accion == Accion.CREAR_VIAJE)) return anterior.accion;
        for (var accion : Accion.values()) if (accion.intencion.matcher(texto).find()) return accion;
        return null;
    }

    private static boolean reprogramacion(String texto) {
        String accion = PETICION.matcher(texto).replaceFirst("");
        return CAMBIO_SALIDA.matcher(accion).find() || MOVER_SALIDA.matcher(accion).find();
    }

    private static AjusteSalida ajuste(String texto) {
        String pedido = PETICION.matcher(texto).replaceFirst("");
        var relativo = DESPLAZAMIENTO.matcher(pedido);
        int horas = 0;
        if (relativo.find()) {
            horas = relativo.group(2).matches("\\d+") ? Integer.parseInt(relativo.group(2)) : 1;
            if (relativo.group(1).startsWith("adelant")) horas = -horas;
        }
        Campo conservar = texto.matches(".*\\bla hora\\b.*") || pedido.startsWith("salir ") ? NUEVA_FECHA
                : texto.matches(".*\\bla fecha\\b.*") || pedido.matches("^(?:pasalo|muevelo) para .*") ? NUEVA_HORA : null;
        return new AjusteSalida(texto.matches(".*\\bproxim[oa] (?:viaje|salida)\\b.*"), conservar, horas);
    }

    private static boolean etiquetado(String mensaje) {
        return ETIQUETA.matcher(mensaje.strip()).find();
    }

    private static EnumMap<Campo, String> extraerReprogramacion(String mensaje, Clock clock, AjusteSalida ajuste) {
        var datos = extraer(mensaje, Accion.REPROGRAMAR.campos, clock);
        String texto = normalizar(mensaje);
        if (ajuste.conservar() == NUEVA_FECHA && !datos.containsKey(NUEVA_HORA)
                && !texto.matches(".*\\b(?:actual|actualmente|programad[oa])\\b.*")) {
            String hora = datos.remove(HORA);
            if (hora != null && !horaAmbigua(texto)) datos.put(NUEVA_HORA, hora);
        }
        return datos;
    }

    private static EnumMap<Campo, String> extraer(String mensaje, List<Campo> campos, Clock clock) {
        var encontrados = new EnumMap<Campo, String>(Campo.class);
        var etiquetas = ETIQUETA.matcher(mensaje.strip());
        String texto = mensaje.strip();
        int inicio = -1;
        Campo campo = null;
        while (etiquetas.find()) {
            if (campo != null) agregar(encontrados, campo, texto.substring(inicio, etiquetas.start()), clock);
            String etiqueta = normalizar(etiquetas.group(1));
            campo = campos.stream().filter(c -> normalizar(c.obligatorio().etiqueta()).equals(etiqueta)).findFirst()
                    .orElseGet(() -> alias(etiqueta, campos));
            inicio = etiquetas.end();
        }
        if (campo != null) agregar(encontrados, campo, texto.substring(inicio), clock);
        var origen = ORIGEN_EXPLICITO.matcher(texto);
        var campoOrigen = campos.contains(ORIGEN) ? ORIGEN : ORIGEN_ACTUAL;
        if (campos.contains(campoOrigen) && !encontrados.containsKey(campoOrigen) && origen.find()
                && !normalizar(origen.group(1)).matches("(?:(?:pasado )?manana|hoy|lunes|martes|miercoles"
                        + "|jueves|viernes|sabado|domingo)"))
            agregar(encontrados, campoOrigen, origen.group(1), clock);
        if (campos.contains(DESTINO) && !encontrados.containsKey(DESTINO)) {
            var destino = DESTINO_VIAJE.matcher(texto);
            if (destino.find()) agregar(encontrados, DESTINO, destino.group(1), clock);
        }
        String normalizado = normalizar(texto);
        if (campos.contains(NUEVA_FECHA) || campos.contains(NUEVA_HORA)) {
            var horario = NUEVO_HORARIO.matcher(normalizado);
            if (horario.find()) {
                var nuevo = horario.group(1);
                if (campos.contains(NUEVA_FECHA) && !encontrados.containsKey(NUEVA_FECHA))
                    agregar(encontrados, NUEVA_FECHA, diaNuevo(ContribucionIntent.sinHoras(nuevo)), clock);
                if (campos.contains(NUEVA_HORA) && !encontrados.containsKey(NUEVA_HORA))
                    agregarHora(encontrados, NUEVA_HORA, nuevo);
                normalizado = normalizado.substring(0, horario.start());
            } else if (!campos.contains(FECHA) && !campos.contains(HORA)) {
                if (campos.contains(NUEVA_FECHA) && !encontrados.containsKey(NUEVA_FECHA))
                    agregar(encontrados, NUEVA_FECHA, diaNuevo(ContribucionIntent.sinHoras(normalizado)), clock);
                if (campos.contains(NUEVA_HORA) && !encontrados.containsKey(NUEVA_HORA))
                    agregarHora(encontrados, NUEVA_HORA, normalizado);
            }
        }
        if (campos.contains(FECHA) && !encontrados.containsKey(FECHA))
            agregar(encontrados, FECHA, ContribucionIntent.sinHoras(normalizado), clock);
        if (campos.contains(HORA) && !encontrados.containsKey(HORA)) agregarHora(encontrados, HORA, normalizado);
        return encontrados;
    }

    private static void agregarHora(Map<Campo, String> datos, Campo campo, String texto) {
        try {
            if (campo == NUEVA_HORA && horaAmbigua(texto)) return;
            var hora = ContribucionIntent.hora(texto);
            if (hora != null) datos.put(campo, hora.toString());
        } catch (java.time.DateTimeException invalida) {
            // The callback will request a corrected time.
        }
    }

    private static String diaNuevo(String texto) {
        return texto.strip().replaceFirst("^(?:el )?(lunes|martes|miercoles|jueves|viernes|sabado|domingo)$", "este $1");
    }

    private static boolean horaAmbigua(String texto) {
        return HORA_AMBIGUA.matcher(texto).find()
                && !texto.matches(".*(?:\\b[ap]\\.? *m\\.?$|\\bde la (?:manana|tarde|noche|madrugada)\\b.*)");
    }

    private static Campo alias(String etiqueta, List<Campo> campos) {
        Campo candidato = switch (etiqueta) {
            case "capacidad" -> CAPACIDAD;
            case "referencias", "punto de referencia" -> REFERENCIAS;
            case "preferencia" -> COMPENSACION;
            case "origen" -> ORIGEN_ACTUAL;
            case "destino" -> DESTINO_ACTUAL;
            case "dia" -> DIA;
            default -> null;
        };
        return candidato != null && campos.contains(candidato) ? candidato : null;
    }

    private static void agregar(Map<Campo, String> datos, Campo campo, String texto, Clock clock) {
        var valor = validar(campo, texto, clock);
        if (valor != null) datos.put(campo, valor);
    }

    private static String validar(Campo campo, String texto, Clock clock) {
        String valor = texto.strip().replaceAll("[.!?]+$", "").strip();
        if (valor.isEmpty() || AgentConversationStore.containsSecrets(valor)) return null;
        try {
            return switch (campo) {
                case CAPACIDAD -> entero(valor);
                case FECHA, NUEVA_FECHA -> java.util.Objects.toString(
                        ContribucionIntent.fechaConDiaSemana(campo == NUEVA_FECHA ? diaNuevo(normalizar(valor)) : normalizar(valor),
                                LocalDate.now(clock)), null);
                case HORA -> hora(valor);
                case NUEVA_HORA -> horaAmbigua(normalizar(valor)) ? null : hora(valor);
                case COMPENSACION -> com.uniride.enums.TipoCompensacion.valueOf(normalizar(valor)
                        .replaceFirst("^(?:prefiero(?: compensar con)?|con|compensar con) +", "")
                        .toUpperCase(Locale.ROOT)).name();
                default -> valor;
            };
        } catch (java.time.DateTimeException | IllegalArgumentException invalido) {
            return null;
        }
    }

    private static String hora(String valor) {
        if (valor.matches("\\d{1,2}")) return LocalTime.of(Integer.parseInt(valor), 0).toString();
        if (valor.matches("\\d:\\d{2}")) valor = "0" + valor;
        return java.util.Objects.toString(ContribucionIntent.hora("a las " + normalizar(valor)), null);
    }

    private static String entero(String valor) {
        var numero = ENTERO.matcher(valor);
        if (!numero.matches()) return null;
        return switch (normalizar(numero.group(1))) {
            case "un", "uno", "una" -> "1";
            case "dos" -> "2";
            case "tres" -> "3";
            case "cuatro" -> "4";
            case "cinco" -> "5";
            case "seis" -> "6";
            default -> Integer.toString(Integer.parseInt(numero.group(1)));
        };
    }

}

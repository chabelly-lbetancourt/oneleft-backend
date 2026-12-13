"""Fixed, synthetic catalog of the volume seed: names, neighbourhoods, places and texts (in Spanish, as the app).

Nothing here is real personal data. The first names are distinct and none is one of the demo accounts.
"""

# Codes of the Java enums. users, notifications and the interests have no OTHER; plans does
ACTIVITIES = (
    "PADEL", "FOOTBALL", "BASKETBALL", "TENNIS", "RUNNING", "CYCLING", "HIKING", "VOLLEYBALL", "SWIMMING", "CLIMBING",
    "GYM", "YOGA", "SKATING", "PADEL_SURF", "PING_PONG", "PETANQUE",
    "CINEMA", "CONCERTS", "THEATER", "MUSEUMS_EXHIBITIONS",
    "BOARD_GAMES", "VIDEO_GAMES", "DANCING", "LANGUAGE_EXCHANGE", "ESCAPE_ROOM",
    "TAPAS", "MEAL", "COFFEE",
)
OTHER = "OTHER"
PLAN_ACTIVITIES = (*ACTIVITIES, OTHER)
LEVELS = ("BEGINNER", "INTERMEDIATE", "ADVANCED")
GENDERS = ("WOMAN", "MAN", "NON_BINARY", "PREFER_NOT_TO_SAY")
ACCESSIBILITY = ("WHEELCHAIR_ACCESSIBLE", "STEP_FREE_ACCESS", "ACCESSIBLE_TOILET", "ACCESSIBLE_PARKING")
DAYS = ("MONDAY", "TUESDAY", "WEDNESDAY", "THURSDAY", "FRIDAY", "SATURDAY", "SUNDAY")
KUDOS_KINDS = ("PUNCTUAL", "GOOD_VIBES", "GREAT_LEVEL", "GREAT_ORGANIZER")

# Activities where a level makes sense for the plan
LEVELLED = frozenset((
    "PADEL", "FOOTBALL", "BASKETBALL", "TENNIS", "RUNNING", "CYCLING", "HIKING", "VOLLEYBALL", "SWIMMING", "CLIMBING",
    "SKATING", "PADEL_SURF", "PING_PONG", "PETANQUE", "DANCING", "LANGUAGE_EXCHANGE",
))

# Names of the demo accounts of the small seed and the realm: never used here
DEMO_FIRST_NAMES = frozenset(("Ana", "Lucía", "Diego", "Marta", "Javier", "Admin"))

WOMEN_FIRST_NAMES = (
    "Nerea", "Carmen", "Laura", "Paula", "Elena", "Sara", "Irene", "Clara", "Alba", "Noelia", "Raquel", "Beatriz",
    "Cristina", "Silvia", "Patricia", "Rocío", "Inés", "Julia", "Natalia", "Lorena", "Eva", "Marina", "Andrea",
    "Sofía", "Teresa", "Pilar", "Rosa", "Begoña", "Ainhoa", "Olga", "Celia", "Amaia",
)
MEN_FIRST_NAMES = (
    "Iván", "Pablo", "Sergio", "Daniel", "Álvaro", "Jorge", "Rubén", "Adrián", "Hugo", "Mario", "Raúl", "Óscar",
    "Alberto", "Fernando", "Carlos", "Miguel", "Luis", "Andrés", "Rafael", "Víctor", "Gonzalo", "Marcos", "Héctor",
    "Ignacio", "Tomás", "Manuel", "Antonio", "Íñigo", "Samuel", "Nicolás", "Joaquín",
)
NEUTRAL_FIRST_NAMES = ("Alex", "Noa", "Ariel", "Sasha", "Robin")

LAST_NAMES = (
    "Vidal", "Soler", "Ortega", "Navarro", "Molina", "Delgado", "Castro", "Romero", "Serrano", "Blanco", "Iglesias",
    "Medina", "Garrido", "Cortés", "Lozano", "Guerrero", "Cano", "Prieto", "Méndez", "Calvo", "Gallego", "Vega",
    "Fuentes", "Carrasco", "Herrera", "Peña", "Rojas", "Marín", "Santos", "Pascual", "Ibáñez", "Ferrer", "Campos",
    "Aguilar", "Nieto", "Arias", "Rubio", "Mora", "Benítez", "Montero", "Crespo", "Vicente", "Pastor", "Sáez",
)

# (name, latitude, longitude) in hundredths of a degree: the approximate zone of a profile has 2 decimals
NEIGHBOURHOODS = (
    ("Chamberí", 4043, -370), ("Lavapiés", 4041, -370), ("Salamanca", 4043, -368), ("Retiro", 4041, -368),
    ("Arganzuela", 4040, -370), ("Moncloa", 4044, -372), ("Tetuán", 4046, -370), ("Chamartín", 4046, -368),
    ("Ciudad Lineal", 4045, -365), ("Moratalaz", 4041, -364), ("Usera", 4038, -371), ("Carabanchel", 4038, -373),
    ("Latina", 4040, -374), ("Vallecas", 4039, -366), ("Hortaleza", 4047, -364), ("Fuencarral", 4049, -370),
    ("Barajas", 4047, -358), ("San Blas", 4043, -361), ("Villaverde", 4035, -370), ("Vicálvaro", 4040, -360),
)

# key: (name, latitude and longitude in millionths of a degree, accessibility features)
PLACES = {
    "vallehermoso": ("Polideportivo Vallehermoso", 40439800, -3707200,
                     ("WHEELCHAIR_ACCESSIBLE", "ACCESSIBLE_TOILET")),
    "canal": ("Polideportivo Canal de Isabel II", 40441600, -3704900, ("STEP_FREE_ACCESS",)),
    "moratalaz": ("Polideportivo Moratalaz", 40407200, -3645100, ("WHEELCHAIR_ACCESSIBLE", "ACCESSIBLE_PARKING")),
    "elipa": ("Instalación deportiva La Elipa", 40420800, -3651500, ("ACCESSIBLE_PARKING",)),
    "chamartin_club": ("Club de tenis Chamartín", 40462100, -3676200, ()),
    "retiro": ("Parque del Retiro, puerta de Alcalá", 40420300, -3688300, ("STEP_FREE_ACCESS",)),
    "madrid_rio": ("Madrid Río, puente de Segovia", 40415100, -3717300,
                   ("WHEELCHAIR_ACCESSIBLE", "STEP_FREE_ACCESS")),
    "casa_campo": ("Casa de Campo, junto al lago", 40418600, -3735500, ()),
    "dehesa": ("Dehesa de la Villa, entrada principal", 40460200, -3718100, ()),
    "juan_carlos": ("Parque Juan Carlos I, entrada sur", 40463100, -3610200, ("ACCESSIBLE_PARKING",)),
    "cercedilla": ("Estación de Cercedilla", 40740300, -4057800, ()),
    "pedriza": ("Canto Cochino, La Pedriza", 40752600, -3893900, ("ACCESSIBLE_PARKING",)),
    "san_juan": ("Embalse de San Juan, playa de la Virgen de la Nueva", 40400800, -4332100, ()),
    "rocodromo": ("Rocódromo de Arganzuela", 40397300, -3696100, ("ACCESSIBLE_TOILET",)),
    "gimnasio": ("Gimnasio municipal de Tetuán", 40458900, -3699300, ("WHEELCHAIR_ACCESSIBLE",)),
    "ideal": ("Cines Ideal", 40413400, -3703200, ("WHEELCHAIR_ACCESSIBLE",)),
    "princesa": ("Cines de la calle Princesa", 40427300, -3714400, ("STEP_FREE_ACCESS",)),
    "sala_norte": ("Sala de conciertos de Príncipe Pío", 40421000, -3720000, ()),
    "sala_centro": ("Sala de conciertos de Malasaña", 40426100, -3704100, ()),
    "teatro_centro": ("Teatro de la plaza de Santa Ana", 40414500, -3700600,
                      ("WHEELCHAIR_ACCESSIBLE", "ACCESSIBLE_TOILET")),
    "teatro_canal": ("Teatros del Canal", 40438300, -3704300, ("WHEELCHAIR_ACCESSIBLE", "ACCESSIBLE_TOILET")),
    "prado": ("Museo del Prado, puerta de Goya", 40413800, -3692100,
              ("WHEELCHAIR_ACCESSIBLE", "STEP_FREE_ACCESS", "ACCESSIBLE_TOILET")),
    "reina_sofia": ("Museo Reina Sofía", 40408000, -3694400, ("WHEELCHAIR_ACCESSIBLE", "ACCESSIBLE_TOILET")),
    "juegos": ("Café de juegos de mesa de Lavapiés", 40409100, -3701000, ()),
    "retro": ("Bar de videojuegos retro de Malasaña", 40425200, -3705300, ()),
    "baile": ("Escuela de baile de Tetuán", 40459300, -3698800, ("STEP_FREE_ACCESS",)),
    "salsa": ("Sala de salsa del barrio de las Letras", 40414200, -3698100, ()),
    "idiomas": ("Bar de intercambio de idiomas de Sol", 40416900, -3703500, ()),
    "escape": ("Escape room de Chamberí", 40434200, -3703100, ()),
    "cava_baja": ("Calle Cava Baja", 40411600, -3709000, ()),
    "ponzano": ("Calle Ponzano", 40441100, -3703200, ()),
    "olavide": ("Plaza de Olavide", 40432300, -3702100, ("STEP_FREE_ACCESS",)),
    "san_miguel": ("Mercado de San Miguel", 40415400, -3709000, ("WHEELCHAIR_ACCESSIBLE",)),
    "cafe_chamberi": ("Cafetería de la plaza de Chamberí", 40432100, -3703600, ()),
    "debod": ("Templo de Debod", 40424000, -3717700, ()),
    "plaza_mayor": ("Plaza Mayor, bajo el reloj", 40415500, -3707400, ("STEP_FREE_ACCESS",)),
}

ACTIVITY_PLACES = {
    "PADEL": ("vallehermoso", "elipa", "chamartin_club"),
    "FOOTBALL": ("elipa", "moratalaz", "madrid_rio"),
    "BASKETBALL": ("vallehermoso", "madrid_rio", "moratalaz"),
    "TENNIS": ("chamartin_club", "elipa"),
    "RUNNING": ("retiro", "madrid_rio", "casa_campo", "dehesa"),
    "CYCLING": ("madrid_rio", "casa_campo", "juan_carlos", "cercedilla"),
    "HIKING": ("cercedilla", "pedriza", "casa_campo"),
    "VOLLEYBALL": ("vallehermoso", "juan_carlos"),
    "SWIMMING": ("canal", "moratalaz", "vallehermoso"),
    "CLIMBING": ("rocodromo", "pedriza"),
    "GYM": ("gimnasio", "canal"),
    "YOGA": ("retiro", "dehesa", "gimnasio"),
    "SKATING": ("madrid_rio", "juan_carlos", "retiro"),
    "PADEL_SURF": ("san_juan",),
    "PING_PONG": ("retiro", "madrid_rio"),
    "PETANQUE": ("dehesa", "retiro", "juan_carlos"),
    "CINEMA": ("ideal", "princesa"),
    "CONCERTS": ("sala_norte", "sala_centro"),
    "THEATER": ("teatro_centro", "teatro_canal"),
    "MUSEUMS_EXHIBITIONS": ("prado", "reina_sofia"),
    "BOARD_GAMES": ("juegos", "olavide"),
    "VIDEO_GAMES": ("retro",),
    "DANCING": ("baile", "salsa"),
    "LANGUAGE_EXCHANGE": ("idiomas", "cafe_chamberi"),
    "ESCAPE_ROOM": ("escape",),
    "TAPAS": ("cava_baja", "ponzano", "san_miguel"),
    "MEAL": ("olavide", "san_miguel", "ponzano"),
    "COFFEE": ("cafe_chamberi", "olavide"),
    "OTHER": ("debod", "plaza_mayor", "retiro", "olavide"),
}

ACTIVITY_LABELS = {
    "PADEL": "pádel", "FOOTBALL": "fútbol", "BASKETBALL": "baloncesto", "TENNIS": "tenis", "RUNNING": "running",
    "CYCLING": "bici", "HIKING": "senderismo", "VOLLEYBALL": "vóley", "SWIMMING": "natación", "CLIMBING": "escalada",
    "GYM": "gimnasio", "YOGA": "yoga", "SKATING": "patines", "PADEL_SURF": "paddle surf", "PING_PONG": "ping-pong",
    "PETANQUE": "petanca", "CINEMA": "cine", "CONCERTS": "conciertos", "THEATER": "teatro",
    "MUSEUMS_EXHIBITIONS": "museos", "BOARD_GAMES": "juegos de mesa", "VIDEO_GAMES": "videojuegos",
    "DANCING": "baile", "LANGUAGE_EXCHANGE": "idiomas", "ESCAPE_ROOM": "escape room", "TAPAS": "tapas",
    "MEAL": "comidas", "COFFEE": "café",
}

TITLES = {
    "PADEL": ("Partido de pádel, faltan dos", "Pádel por la tarde, nivel medio", "Pachanga de pádel"),
    "FOOTBALL": ("Fútbol 7, nos falta gente", "Pachanga de fútbol", "Partidillo de fútbol sala"),
    "BASKETBALL": ("Baloncesto 3x3", "Unas canastas al aire libre", "Partido de baloncesto"),
    "TENNIS": ("Tenis, peloteo y partido", "Busco pareja de tenis", "Dobles de tenis"),
    "RUNNING": ("Rodaje suave de 8 km", "Series en el parque", "Salir a correr en grupo"),
    "CYCLING": ("Ruta en bici tranquila", "Vuelta en bici por el río", "Bici de montaña"),
    "HIKING": ("Ruta de senderismo por la sierra", "Paseo largo por el monte", "Senderismo con vistas"),
    "VOLLEYBALL": ("Vóley, nos faltan dos", "Partido de vóley", "Vóley playa en Madrid"),
    "SWIMMING": ("Nadar unos largos", "Piscina y largos tranquilos", "Entreno de natación"),
    "CLIMBING": ("Escalada en rocódromo", "Bloque para principiantes", "Escalada y vías fáciles"),
    "GYM": ("Entreno de fuerza en compañía", "Circuito en el gimnasio", "Gimnasio y estiramientos"),
    "YOGA": ("Yoga al aire libre", "Sesión de yoga suave", "Yoga y meditación"),
    "SKATING": ("Patinar por el río", "Ruta en patines", "Patines para empezar"),
    "PADEL_SURF": ("Paddle surf en el embalse", "Mañana de paddle surf", "Paddle surf y baño"),
    "PING_PONG": ("Ping-pong en el parque", "Partidas de ping-pong", "Torneíllo de ping-pong"),
    "PETANQUE": ("Petanca entre amigos", "Partida de petanca", "Petanca y merienda"),
    "CINEMA": ("Cine en versión original", "Sesión de cine y charla", "Estreno de la semana"),
    "CONCERTS": ("Concierto en sala pequeña", "Música en directo", "Concierto y algo después"),
    "THEATER": ("Teatro y cena ligera", "Función de teatro", "Comedia en el teatro"),
    "MUSEUMS_EXHIBITIONS": ("Visita al museo", "Exposición temporal", "Paseo por las salas del museo"),
    "BOARD_GAMES": ("Juegos de mesa, nivel tranquilo", "Tarde de juegos de mesa", "Partida de juegos de estrategia"),
    "VIDEO_GAMES": ("Torneo de videojuegos", "Retro y partidas", "Videojuegos en buena compañía"),
    "DANCING": ("Clase de salsa abierta", "Baile social", "Bachata para principiantes"),
    "LANGUAGE_EXCHANGE": ("Intercambio de inglés y español", "Charla en francés", "Practicar idiomas tomando algo"),
    "ESCAPE_ROOM": ("Escape room, falta gente", "Sala de escape de misterio", "Escape room de terror"),
    "TAPAS": ("Ruta de tapas", "Unas cañas y tapas", "Tapeo por el barrio"),
    "MEAL": ("Comida en grupo", "Menú del día compartido", "Cena tranquila"),
    "COFFEE": ("Café y charla", "Café en la plaza", "Desayuno y café"),
    "OTHER": ("Plan diferente en el centro", "Algo distinto esta tarde", "Plan alternativo"),
}

DESCRIPTIONS = (
    "Plan tranquilo, sin prisas. Si llegas un poco tarde, avisa por el chat.",
    "Buen ambiente y nivel para todos. Trae agua.",
    "Nos vemos en el punto de encuentro cinco minutos antes.",
    "Es la primera vez que lo organizo, cualquier idea es bienvenida.",
    "Somos gente de todas las edades, se viene a pasarlo bien.",
    "Si hace mal tiempo lo hablamos por el chat.",
    "Al terminar solemos tomar algo cerca.",
    "Plan corto, en un par de horas hemos terminado.",
    "Hay sitio para dejar las cosas. Puntualidad, por favor.",
    "Vengo con una amiga, buscamos gente para completar.",
)

MATERIAL = {
    "PADEL": ("Bote de pelotas", "Pala de repuesto", "Agua para todos"),
    "FOOTBALL": ("Balón", "Petos de dos colores", "Conos"),
    "BASKETBALL": ("Balón", "Agua para todos"),
    "TENNIS": ("Bote de pelotas", "Raqueta de repuesto"),
    "RUNNING": ("Agua para todos",),
    "CYCLING": ("Kit de reparación", "Bomba de aire"),
    "HIKING": ("Mapa de la ruta", "Botiquín", "Algo de comer"),
    "VOLLEYBALL": ("Balón", "Red"),
    "SWIMMING": ("Gafas de repuesto",),
    "CLIMBING": ("Cuerda", "Magnesio", "Cintas exprés"),
    "GYM": ("Esterillas",),
    "YOGA": ("Esterillas", "Bloques de yoga"),
    "SKATING": ("Protecciones", "Casco de repuesto"),
    "PADEL_SURF": ("Tabla extra", "Neopreno"),
    "PING_PONG": ("Palas", "Pelotas de ping-pong"),
    "PETANQUE": ("Juego de bolas", "Metro"),
    "BOARD_GAMES": ("Un juego de estrategia", "Una baraja", "Dados"),
    "VIDEO_GAMES": ("Mando extra",),
    "DANCING": ("Altavoz",),
    "TAPAS": (),
    "MEAL": (),
    "COFFEE": (),
    "LANGUAGE_EXCHANGE": ("Tarjetas de temas",),
    "OTHER": ("Algo de comer", "Agua para todos"),
}

# Cost per person in euro cents (low, high), for the activities that usually cost something
COSTS = {
    "PADEL": (400, 800), "TENNIS": (300, 700), "SWIMMING": (300, 600), "CLIMBING": (800, 1500), "GYM": (400, 800),
    "PADEL_SURF": (1500, 3000), "CINEMA": (600, 1000), "CONCERTS": (1500, 3500), "THEATER": (1500, 3000),
    "MUSEUMS_EXHIBITIONS": (0, 1500), "BOARD_GAMES": (300, 600), "VIDEO_GAMES": (300, 800), "DANCING": (500, 1200),
    "ESCAPE_ROOM": (1500, 2500), "TAPAS": (1000, 2000), "MEAL": (1500, 3000), "COFFEE": (200, 500),
}

OTHER_ACTIVITY_NAMES = ("Fotografía urbana", "Ajedrez", "Huerto urbano", "Mercadillo", "Cerámica", "Voluntariado")

BIOS = (
    "Me apunto a casi todo si es al aire libre.",
    "Acabo de mudarme al barrio y quiero conocer gente.",
    "Deporte entre semana y planes tranquilos el finde.",
    "Pádel los martes y alguna ruta en bici si hace bueno.",
    "Siempre con ganas de un buen café y buena conversación.",
    "Corro despacio pero llego a todo.",
    "Me encantan los juegos de mesa y las tardes largas.",
    "Busco compañía para ir al cine.",
    "Aprendiendo a escalar, paciencia conmigo.",
    "Tapas, conciertos y lo que surja.",
    "Teletrabajo y necesito salir de casa.",
    "Hace poco que vivo en Madrid, conozco poco la ciudad.",
    "Me gusta organizar y que todo salga bien.",
    "Practico idiomas siempre que puedo.",
    "Montaña en cuanto hay ocasión.",
)

REQUEST_MESSAGES = (
    "¡Hola! Me encantaría unirme, soy puntual.",
    "Tengo nivel medio, ¿me hacéis hueco?",
    "Voy con ganas, es la primera vez que lo pruebo.",
    "Vivo cerca, me viene genial.",
    "Si queda sitio, me apunto.",
    "Hace tiempo que no juego, pero me defiendo.",
)

CHAT_LINES = (
    "¡Hola a todos!",
    "Llego cinco minutos antes, os espero en la puerta",
    "¿Alguien viene desde el centro?",
    "Yo llevo agua de sobra",
    "Perfecto, nos vemos allí",
    "Voy un pelín justo, pero llego",
    "¿Hay sitio para aparcar cerca?",
    "Qué ganas, hace mucho que no lo hago",
    "Estoy en la entrada principal",
    "Gracias por organizar",
    "¿Seguimos en pie con este tiempo?",
    "Sí, el plan sigue",
    "Os veo en la entrada",
    "Llevo lo que falta del material",
    "¡Qué buen plan ha salido!",
    "La próxima repetimos",
    "Ya estoy aquí",
    "Me retraso diez minutos, lo siento",
    "¿Alguien quiere tomar algo después?",
    "Genial, contad conmigo",
)

ALERT_NAMES = ("{label} cerca de casa", "{label} entre semana", "{label} el finde", "Planes de {label}",
               "{label} después del trabajo")

# Hours of a day, "HH:MM", for alerts (from, to) and quiet hours (start, end)
ALERT_HOURS = (("07:00", "10:00"), ("18:00", "22:00"), ("10:00", "14:00"), ("16:00", "21:00"))
QUIET_HOURS = (("23:00", "08:00"), ("22:30", "07:30"), ("00:00", "09:00"))

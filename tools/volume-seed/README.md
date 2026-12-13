# Seed de volumen (backend#167)

Generador de los datos del modo volumen: **50 personas y 500 planes** sintéticos, coherentes entre los seis
servicios (`users`, `plans`, `social`, `reputation`, `notifications`, `chat`) y con Keycloak. Solo usa la biblioteca
estándar de Python (3.11 o posterior); no instala nada.

El diseño (esquemas, reglas, borrado y regeneración en cada arranque) es el de backend#167; este README explica cómo
se usa el generador.

## Qué genera

| Fichero | Contenido |
|---|---|
| `<svc>/src/main/resources/seed-volume/<svc>.jsonl` | Un fichero por servicio: cabecera, registro `ids` y los registros de ese servicio |
| `oneleft-infra/docker/keycloak/oneleft-volume-users.json` | Las 50 cuentas `volNN@oneleft.test` para Keycloak, sin contraseña (solo con `--keycloak-out`) |

- Todos los ficheros salen de **un único "mundo" en memoria** (`volume_seed/world.py`): cada servicio es una
  proyección de él (`volume_seed/projections.py`), así que ningún servicio se inventa datos propios.
- **No hay fechas absolutas.** Todo instante es un entero de segundos relativo al ancla A (campos `*Sec`, negativo =
  antes de A). El ancla la fija `volume/run-volume.sh` de `oneleft-infra` en cada ejecución y cada seeder convierte con
  `anchor.plusSeconds(sec)`. Por eso los ficheros no cambian de un día a otro.
- **Determinista**: PRNG propio SplitMix64 con semilla fija (`SEED = 167`), un flujo por entidad, aritmética entera e
  identificadores estables (`UUID.nameUUIDFromBytes("oneleft:volume:person:NN")` y equivalentes). Dos ejecuciones dan
  los mismos bytes en cualquier Python 3.11+.
- **Sin secretos**: el fichero de Keycloak no lleva `credentials`. La contraseña de prueba de las 50 personas la pone
  `keycloak/sync-volume-users.sh` de `oneleft-infra`, que la lee de `VOLUME_USERS_PASSWORD` en ese momento.
- La cabecera de cada fichero lleva `bodySha256`, los recuentos por tipo de registro y un `worldHash` común a los siete
  ficheros: si un seeder recibe ficheros de dos generaciones distintas, lo detecta.

## Uso

Desde la raíz de `oneleft-backend`.

Generar los seis JSONL y el fichero de Keycloak de `oneleft-infra` (los dos repositorios clonados uno al lado del
otro, como en `~/IdeaProjects/oneleft`):

```bash
python3 tools/volume-seed/generate.py --keycloak-out ../oneleft-infra/docker/keycloak/oneleft-volume-users.json
```

Solo los JSONL del backend:

```bash
python3 tools/volume-seed/generate.py
```

Comprobar sin escribir nada (lo que hace la CI):

```bash
python3 tools/volume-seed/generate.py --check
```

`--check` vuelve a generar todo en memoria, valida todas las reglas del contrato y compara byte a byte con los
ficheros del disco (y con el de Keycloak si se pasa `--keycloak-out`). Códigos de salida: `0` si todo cuadra, `1` si
hay diferencias o reglas incumplidas (dice qué fichero y la primera línea distinta, o la regla rota) y `2` si el uso es
incorrecto.

El generador también falla (código `1`, sin escribir nada) si el mundo que construye incumple alguna regla dura.

## Cómo regenerar tras un cambio

1. Cambiar el generador (`volume_seed/catalog.py` para nombres y textos, `volume_seed/world.py` para el reparto).
2. Ejecutar los tests y regenerar con `--keycloak-out` (comando de arriba).
3. Revisar el diff de los JSONL: es grande, pero debe ser coherente con el cambio.
4. Subir **a la vez** los JSONL del backend y `oneleft-volume-users.json` de `oneleft-infra`: llevan el mismo
   `worldHash`, y si se separan, `sync-volume-users.sh` crearía nombres distintos de los que siembran los servicios.
5. En el entorno local, volver a sincronizar las cuentas (`keycloak/sync-volume-users.sh`) y lanzar
   `volume/run-volume.sh`: cada ejecución borra lo que generó la anterior y lo vuelve a sembrar con un ancla nueva.

Reducir el número de personas o de planes deja filas de ids que ya no están en el registro `ids`: en ese caso hay que
retirar las BD `_volume` (`drop-volume.sh`) antes de volver a prepararlas.

## Reglas que se comprueban

`volume_seed/rules.py` valida los ficheros ya escritos (no el mundo en memoria), con un nombre por regla en cada error
(`plans.overlap: …`):

- Estructura: cabeceras, `bodySha256`, recuentos, `worldHash`, registro `ids`, campos exactos de cada registro y
  ninguna fecha absoluta.
- Personas: 50 en orden, 45 altas entre A-90 d y A-60 d y 5 "recién llegadas" entre A-7 d y A-2 d, nombres de pila
  distintos y ajenos a las cuentas de demostración, cuentas de Keycloak sin credenciales.
- Planes: 458 pasados, 6 en curso y 36 futuros (estos entre A+20 min y A+47 h 30 min, siempre antes de 48 h), 423
  terminados y 37 cancelados (20 por la organización, 5 de ellos a menos de 1 h del inicio, 15 por mínimo no
  alcanzado y 2 futuros), estado en A, `remindedAt` en sus tres casos, mínimo, cierre de asistencia, participantes,
  lista de espera, solicitudes, llegadas, check-ins, material y audiencia.
- Calendario: nadie está en dos planes que se solapan (organización, participación, lista de espera o solicitud
  pendiente), como mucho 2 planes por persona y día, y nadie publica con 5 planes activos.
- Coherencia entre servicios: nombres completos, demografía y zona, check-ins y asistencias de reputación frente a
  plans, cancelaciones, actividad del feed (lo que habría guardado `FeedService`), autores del chat, kudos y avales.

## Tests

```bash
python3 -m unittest discover -s tools/volume-seed/tests -t tools/volume-seed
```

- `test_ids_and_prng.py`: vectores de ids del contrato (y que difieren de `uuid.uuid3`) y el PRNG.
- `test_generator.py`: dos ejecuciones dan los mismos bytes, formato, `bodySha256` y `worldHash`, edades en la fecha
  de A (también un 29 de febrero), tramos, horizonte de 48 h, solapes y el CLI (`--check`, códigos de salida).
- `test_rules.py`: una prueba por regla que rompe una sola cosa en una copia de los ficheros y comprueba que esa regla
  lo detecta.

La cobertura se puede medir con el módulo estándar `trace` (sin dependencias nuevas).

## Estructura

```
tools/volume-seed/
  generate.py          CLI: genera o comprueba
  volume_seed/
    ids.py             identificadores estables (iguales a los de Java)
    prng.py            SplitMix64 y un flujo por entidad
    catalog.py         nombres, barrios, lugares y textos sintéticos
    world.py           el mundo: personas, planes y todo lo que cuelga de ellos
    projections.py     lo que ve cada servicio
    rules.py           reglas del contrato
    writer.py          JSON compacto, cabeceras y worldHash
  tests/               unittest
```

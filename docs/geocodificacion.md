# Geocodificación (búsqueda de direcciones)

El backend es el único que habla con el proveedor (**Geoapify**). El frontend llama a estos endpoints y nunca ve la clave. No usa la base de datos: buscar no guarda ni confirma nada; la ubicación se guarda al confirmar una dirección (`/api/addresses`).

## Configuración

| Variable | Uso | Por defecto |
|---|---|---|
| `GEOAPIFY_API_KEY` | Clave de la API | vacía (búsqueda no disponible) |

Para obtenerla: crear una cuenta en <https://myprojects.geoapify.com>, crear un proyecto y copiar su API key al `.env`; luego reiniciar el backend. Sin clave la aplicación arranca, avisa en el log y los endpoints responden 503.

Los demás valores están en `app.geocoding` (`application.yaml`): tiempos máximos (3 s para conectar, 10 s de respuesta), memoria (10 minutos, 500 respuestas), límites y punto de prioridad.

## Endpoints

Requieren sesión y permiso de crear o editar direcciones (`ADDRESS_CREATE` o `ADDRESS_UPDATE`): clientes y administradores.

```
GET /api/geocoding/autocomplete?q=colo&limit=5                   mismos parámetros que search
GET /api/geocoding/search?q=Av.%20Col%C3%B3n%201000&limit=5     q: 3 a 200 caracteres; limit: 1 a 8 (5)
GET /api/geocoding/reverse?lat=-38.0055&lon=-57.5426
Authorization: Bearer <token>
```

```json
{
  "results": [
    {
      "formatted": "…",
      "street": "…", "streetNumber": "…", "city": "…", "province": "…", "zipCode": "…",
      "countryCode": "AR",
      "latitude": -38.011045, "longitude": -57.535133,
      "precision": "building"
    }
  ],
  "attribution": "Powered by Geoapify · © OpenStreetMap contributors"
}
```

- Cualquier dato puede venir en `null` salvo las coordenadas. Sin resultados: `200` con `results` vacío.
- En `search`, primero se ordenan los de Mar del Plata, después el resto de Argentina y por último los demás.
- `precision` indica qué tan fino es el resultado (`building`, `street`, `city`…). Con `building` o `amenity` (un edificio o lugar concreto) el punto suele ser preciso; con `street`, `postcode` o `city` conviene que el usuario lo ajuste.
- **`attribution` debe mostrarse** junto a los resultados (lo exige el plan gratuito).

## Errores

| HTTP | `code` | Situación |
|---|---|---|
| 400 | — | Parámetros inválidos |
| 401 / 403 | — | Sin sesión o sin permiso |
| 429 | — | Límite propio (por usuario o global); trae `Retry-After` |
| 429 | `GEOCODING_QUOTA_EXCEEDED` | El proveedor informó límite alcanzado; no se lo vuelve a llamar por 60 s |
| 503 | `GEOCODING_NOT_CONFIGURED`, `GEOCODING_REJECTED_KEY` | Falta la clave o es inválida |
| 504 | `GEOCODING_TIMEOUT` | El proveedor tardó demasiado |
| 502 | `GEOCODING_CONNECTION`, `GEOCODING_BAD_RESPONSE` | Sin conexión o respuesta inesperada |

En todos los casos los datos se pueden escribir a mano y el punto se marca tocando el mapa (no depende de Geoapify).

## Sugerencias (`/autocomplete`)

Es el que usa el buscador del formulario. Solo devuelve resultados de Argentina.

| Texto | Qué se consulta |
|---|---|
| Sin localidad | 25 km alrededor de Mar del Plata. Si no hay nada, todo el país |
| `calle, localidad` | Se ubica la localidad y se busca la calle a 15 km. No se agregan resultados de otras zonas |
| `calle, Mar del Plata` | Como sin localidad, pero sin ampliar al país |

Dentro de un radio, si el texto no tiene altura y lo devuelto no incluye calles ni edificios, se piden además las calles (que van primero). Para eso se usa `/v1/geocode/search` con `type=street`: el autocompletado solo compara el comienzo del nombre y con «Güemes» no encuentra «Martín Miguel de Güemes». No se filtra por calles desde el principio porque con nombres a medias («Colo») ocultaría la avenida Colón.

Cada consulta al proveedor se cuenta en los límites y se guarda en memoria. Por búsqueda son entre 1 y 3: una normalmente; dos si faltan calles, si no hay nada cerca o si hay localidad; tres con localidad sin calles.

Limitaciones: la ampliación al país ocurre solo si no hay **nada** cerca (para otra ciudad hay que escribirla después de una coma), y una localidad mal escrita puede ubicarse en otro lugar.

## Uso desde el frontend

El servidor no autocompleta por su cuenta: **cada llamada la decide el frontend** y puede costar créditos. Angular espera 450 ms sin teclas, pide desde 3 caracteres, cancela el pedido anterior y no repite el mismo texto.

`/search` se conserva (`/v1/geocode/search` con prioridad en Mar del Plata), aunque el formulario ya no lo usa.

## Límites y privacidad

- Por usuario: 30 pedidos por minuto. Global hacia el proveedor: 5 por segundo y 2.500 en 24 horas (el plan gratuito permite 3.000 créditos diarios). Se cuentan en memoria y se reinician con la aplicación.
- Las respuestas repetidas salen de la memoria (10 minutos); no se guardan en disco ni en la base.
- No se registran la clave, los textos buscados ni las coordenadas: los avisos solo dicen el motivo y el código HTTP.
- Lo buscado **se envía a Geoapify**: conviene avisarlo en la pantalla.
- Como son pedidos `GET`, el texto y las coordenadas van en la URL. En producción, el proxy no debería registrar la cadena de consulta de `/api/geocoding`.

## Almacenar las coordenadas (revisado el 2026-12-07)

La aplicación guarda el punto que el usuario confirma. Lo que dicen las fuentes oficiales:

- Los [términos](https://www.geoapify.com/terms-and-conditions/) (versión 5, 2/2/2024) **no mencionan** guardar, copiar ni conservar resultados.
- El [FAQ de la API de geocodificación](https://www.geoapify.com/geocoding-api/) afirma que no restringen guardar los resultados, siempre que se conserve la atribución de la fuente junto a lo guardado. No nombra el plan gratuito.
- Sobre uso comercial del plan gratuito, los términos son más estrechos que el FAQ de precios: lo permiten en producción «con algunas limitaciones» y piden consultarlos.

Antes de un uso real conviene pedirles confirmación por escrito. La atribución obligatoria en el plan gratuito es la de Geoapify y la de OpenStreetMap: mostrarla también donde se muestren puntos guardados. Geoapify además registra cada pedido (incluido el texto buscado), normalmente hasta 24 horas, según su [política de privacidad](https://www.geoapify.com/privacy-policy/).

## Reglas de las direcciones

- Solo Argentina (`countryCode` `AR`, se acepta en minúsculas).
- Toda dirección que se crea o edita queda con latitud, longitud y confirmación; la fecha la pone el servidor. Cambiar calle, altura, ciudad, código postal o provincia exige un punto nuevo; piso y departamento no.
- Un pedido con envío rechaza (409) direcciones que no cumplan. El retiro en el local no usa dirección.
- Las direcciones anteriores no se modifican: se completan al editarlas.
- El servidor comprueba, sin consultar a Geoapify, que el punto esté dentro del contorno de Argentina (continente, Tierra del Fuego, Malvinas, Georgias y Sandwich del Sur; no la Antártida) o a menos de 2 km. Contorno: Natural Earth 1:10m (dominio público) en `src/main/resources/geo/argentina.txt`. Es aproximado: acepta puntos extranjeros pegados a la frontera.

## Cambiar de proveedor

Implementar `features/geocoding/provider/GeocodingProvider` y reemplazar a `GeoapifyGeocodingProvider`. El controlador, el servicio y las respuestas no cambian.

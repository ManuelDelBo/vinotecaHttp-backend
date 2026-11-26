package com.utn.corralon.validation;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.deser.std.StdDeserializer;

/**
 * Lee un entero JSON y rechaza cualquier otra cosa.
 *
 * Por defecto Jackson convierte 2.5 en 2 y "3" en 3 al llenar un Integer. En
 * campos como la cantidad de un item del carrito eso equivale a cambiar en
 * silencio lo que pidio el cliente: aca se responde 400.
 *
 * Uso: {@code @JsonDeserialize(using = StrictIntegerDeserializer.class)}.
 */
public class StrictIntegerDeserializer extends StdDeserializer<Integer> {

    public StrictIntegerDeserializer() {
        super(Integer.class);
    }

    @Override
    public Integer deserialize(JsonParser parser, DeserializationContext context) {
        if (parser.currentToken() == JsonToken.VALUE_NUMBER_INT) {
            return parser.getIntValue();
        }

        return (Integer) context.handleUnexpectedToken(Integer.class, parser);
    }
}

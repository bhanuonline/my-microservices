package com.example.partnerapi.error;

import com.fasterxml.jackson.databind.JsonMappingException;

/**
 * Renders Jackson error locations as client-friendly paths.
 */
public final class JsonPaths {

    private JsonPaths() {
    }

    /**
     * Converts Jackson's reference chain into a JSON-path-like string, e.g. {@code items[0].qty}.
     *
     * @param ex Jackson mapping exception carrying a path
     * @return dotted path, or {@code $} when the error is at the document root
     */
    public static String of(JsonMappingException ex) {
        StringBuilder sb = new StringBuilder();
        for (JsonMappingException.Reference ref : ex.getPath()) {
            if (ref.getFieldName() != null) {
                if (!sb.isEmpty()) {
                    sb.append('.');
                }
                sb.append(ref.getFieldName());
            } else if (ref.getIndex() >= 0) {
                sb.append('[').append(ref.getIndex()).append(']');
            }
        }
        return sb.isEmpty() ? "$" : sb.toString();
    }
}

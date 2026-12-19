package com.example.partnerapi.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.Iterator;
import java.util.Map;

/**
 * <a href="https://www.rfc-editor.org/rfc/rfc7396">RFC 7396 JSON Merge Patch</a>.
 *
 * <p>Rules: a member in the patch replaces the target member; {@code null} removes it;
 * nested objects merge recursively; arrays and scalars are replaced whole.
 * <pre>{@code
 * target {"name":"A","price":{"amount":"10.00","currency":"INR"},"description":"x"}
 * patch  {"price":{"amount":"12.00"},"description":null}
 * result {"name":"A","price":{"amount":"12.00","currency":"INR"}}
 * }</pre>
 * Chosen over JSON Patch (RFC 6902) because partners can write it by hand: it looks like the
 * resource itself.
 */
public final class JsonMergePatch {

    private JsonMergePatch() {
    }

    /**
     * @param target current document (not modified)
     * @param patch  merge patch
     * @return a new document with the patch applied
     */
    public static JsonNode apply(JsonNode target, JsonNode patch) {
        if (!patch.isObject()) {
            return patch.deepCopy();
        }
        ObjectNode result = target != null && target.isObject()
                ? ((ObjectNode) target).deepCopy()
                : JsonNodeFactory.instance.objectNode();
        Iterator<Map.Entry<String, JsonNode>> it = patch.fields();
        while (it.hasNext()) {
            Map.Entry<String, JsonNode> e = it.next();
            if (e.getValue().isNull()) {
                result.remove(e.getKey());
            } else {
                result.set(e.getKey(), apply(result.get(e.getKey()), e.getValue()));
            }
        }
        return result;
    }
}

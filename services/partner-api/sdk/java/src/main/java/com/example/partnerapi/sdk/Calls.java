package com.example.partnerapi.sdk;

import java.net.http.HttpHeaders;
import java.util.List;
import java.util.Map;

/** Maps the generated clients' checked exceptions onto the SDK's unchecked ones. */
final class Calls {

    /** A generated call. */
    interface Call<T> {
        T run() throws Exception;
    }

    private Calls() {
    }

    static <T> T call(Call<T> call) {
        try {
            return call.run();
        } catch (com.example.partnerapi.sdk.v1.client.ApiException e) {
            throw convert(e.getCode(), e.getResponseHeaders(), e.getResponseBody(), e);
        } catch (com.example.partnerapi.sdk.v2.client.ApiException e) {
            throw convert(e.getCode(), e.getResponseHeaders(), e.getResponseBody(), e);
        } catch (PartnerApiException e) {
            throw e;
        } catch (Exception e) {
            throw new PartnerApiException(e.getMessage(), e);
        }
    }

    private static PartnerApiException convert(int code, HttpHeaders headers, String body, Exception e) {
        return code == 0 ? new PartnerApiException("Transport error: " + e.getMessage(), e) : ProblemException.of(code, headers, body);
    }

    static String etag(Map<String, List<String>> headers) {
        return headers.entrySet().stream().filter(h -> h.getKey().equalsIgnoreCase("ETag"))
                .flatMap(h -> h.getValue().stream()).findFirst().orElse(null);
    }
}

package org.zkoss.zkpreview;

import java.util.Map;

/** Outcome of a {@code /zkau/web/*} resource request, or of a server event ({@code POST /zkau}). */
public final class ResourceResult {
    private final boolean found;
    private final int status;
    private final String contentType;
    private final byte[] body;
    private final Map<String, String> headers;

    private ResourceResult(boolean found, int status, String contentType, byte[] body, Map<String, String> headers) {
        this.found = found;
        this.status = status;
        this.contentType = contentType;
        this.body = body;
        this.headers = Map.copyOf(headers);
    }

    public static ResourceResult of(int status, String contentType, byte[] body) {
        return new ResourceResult(true, status, contentType, body, Map.of());
    }

    public static ResourceResult notFound() {
        return new ResourceResult(false, 404, null, new byte[0], Map.of());
    }

    /** This result with response headers ZK set, such as a server event's {@code ZK-SID}. */
    public ResourceResult withHeaders(Map<String, String> zkHeaders) {
        return new ResourceResult(found, status, contentType, body, zkHeaders);
    }

    /** Response headers to pass on besides the content type; empty for a resource. */
    public Map<String, String> getHeaders() {
        return headers;
    }

    public boolean isFound() {
        return found;
    }

    public int getStatus() {
        return status;
    }

    public String getContentType() {
        return contentType;
    }

    public byte[] getBody() {
        return body;
    }
}

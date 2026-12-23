package org.zkoss.zkpreview.mockcore;

import java.io.BufferedReader;
import java.io.StringReader;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Package-agnostic core of the mock {@code HttpServletRequest} (review M1, Bridge pattern). Holds the
 * request shape ({@code servletPath}/{@code pathInfo}/{@code method}), the lowercased header map, the
 * attribute map and every constant getter; the jakarta/javax adapters add only the servlet-typed
 * members (the session, cookies, input stream, async/upgrade, {@code login}/{@code logout}).
 *
 * <p>Covers the three request shapes the launcher dispatches: a ZUL page render ({@code servletPath}
 * = the zul path, {@code pathInfo} = null), and a {@code /zkau/web/*} resource fetch
 * ({@code servletPath} = {@code "/zkau"}, {@code pathInfo} = the remainder), and an AU request
 * ({@code POST /zkau} with a form body, see {@link #setBody}).
 */
public class MockHttpServletRequestCore {

    private static final String FORM_CONTENT_TYPE = "application/x-www-form-urlencoded";

    private final String servletPath;
    private final String pathInfo;
    private final String method;
    private final Map<String, Object> attributes = new HashMap<>();
    private final Map<String, String> headers = new HashMap<>();
    private final Map<String, String[]> parameters = new LinkedHashMap<>();
    private byte[] body = new byte[0];
    private String contentType;

    public MockHttpServletRequestCore(String servletPath, String pathInfo, String method) {
        this.servletPath = servletPath;
        this.pathInfo = pathInfo;
        this.method = method;
    }

    public void setHeader(String name, String value) {
        headers.put(name.toLowerCase(Locale.ROOT), value);
    }

    public String getServletPath() {
        return servletPath;
    }

    public String getPathInfo() {
        return pathInfo;
    }

    public String getRequestURI() {
        return servletPath + (pathInfo == null ? "" : pathInfo);
    }

    public StringBuffer getRequestURL() {
        return new StringBuffer("http://localhost:8080" + getRequestURI());
    }

    public String getContextPath() {
        return "";
    }

    public String getQueryString() {
        return null;
    }

    public String getMethod() {
        return method;
    }

    public String getScheme() {
        return "http";
    }

    public String getServerName() {
        return "localhost";
    }

    public int getServerPort() {
        return 8080;
    }

    public String getLocalAddr() {
        return "127.0.0.1";
    }

    public String getLocalName() {
        return "localhost";
    }

    public int getLocalPort() {
        return 8080;
    }

    public String getRemoteAddr() {
        return "127.0.0.1";
    }

    public String getRemoteHost() {
        return "localhost";
    }

    public int getRemotePort() {
        return 12345;
    }

    public boolean isSecure() {
        return false;
    }

    public String getHeader(String name) {
        return headers.get(name.toLowerCase(Locale.ROOT));
    }

    public Enumeration<String> getHeaders(String name) {
        String v = getHeader(name);
        return v == null ? Collections.emptyEnumeration() : Collections.enumeration(List.of(v));
    }

    public Enumeration<String> getHeaderNames() {
        return Collections.enumeration(headers.keySet());
    }

    public int getIntHeader(String name) {
        String v = getHeader(name);
        return v == null ? -1 : Integer.parseInt(v);
    }

    public long getDateHeader(String name) {
        return -1L;
    }

    public boolean isRequestedSessionIdValid() {
        return true;
    }

    public boolean isRequestedSessionIdFromCookie() {
        return false;
    }

    public boolean isRequestedSessionIdFromURL() {
        return false;
    }

    public boolean isRequestedSessionIdFromUrl() {
        return false;
    }

    public Object getAttribute(String name) {
        return attributes.get(name);
    }

    public Enumeration<String> getAttributeNames() {
        return Collections.enumeration(attributes.keySet());
    }

    public void setAttribute(String name, Object o) {
        attributes.put(name, o);
    }

    public void removeAttribute(String name) {
        attributes.remove(name);
    }

    /**
     * The request body. A form body ({@code application/x-www-form-urlencoded}, what ZK's client
     * posts to {@code /zkau}) also becomes the request's parameters, as a container does.
     */
    public void setBody(String contentType, byte[] body) {
        this.contentType = contentType;
        this.body = body.clone();
        parameters.clear();
        if (contentType != null && contentType.toLowerCase(Locale.ROOT).startsWith(FORM_CONTENT_TYPE)) {
            parameters.putAll(parseForm(new String(body, StandardCharsets.UTF_8)));
        }
    }

    /** The parameters of a URL-encoded form, in order; a name given more than once keeps every value. */
    public static Map<String, String[]> parseForm(String form) {
        Map<String, String[]> parsed = new LinkedHashMap<>();
        for (String pair : form.split("&")) {
            if (pair.isEmpty()) {
                continue;
            }
            int eq = pair.indexOf('=');
            String name = decode(eq < 0 ? pair : pair.substring(0, eq));
            String value = eq < 0 ? "" : decode(pair.substring(eq + 1));
            String[] values = parsed.get(name);
            String[] grown = values == null ? new String[1] : java.util.Arrays.copyOf(values, values.length + 1);
            grown[grown.length - 1] = value;
            parsed.put(name, grown);
        }
        return parsed;
    }

    private static String decode(String text) {
        return URLDecoder.decode(text, StandardCharsets.UTF_8);
    }

    /** The body bytes, for the adapters' {@code getInputStream}. */
    protected byte[] body() {
        return body.clone();
    }

    public String getParameter(String name) {
        String[] values = parameters.get(name);
        return values == null || values.length == 0 ? null : values[0];
    }

    public Map<String, String[]> getParameterMap() {
        return Collections.unmodifiableMap(parameters);
    }

    public Enumeration<String> getParameterNames() {
        return Collections.enumeration(parameters.keySet());
    }

    public String[] getParameterValues(String name) {
        String[] values = parameters.get(name);
        return values == null ? null : values.clone();
    }

    public Locale getLocale() {
        return Locale.getDefault();
    }

    public Enumeration<Locale> getLocales() {
        return Collections.enumeration(Collections.singletonList(Locale.getDefault()));
    }

    public String getCharacterEncoding() {
        return null;
    }

    public void setCharacterEncoding(String env) {
    }

    public int getContentLength() {
        return body.length == 0 ? -1 : body.length;
    }

    public long getContentLengthLong() {
        return getContentLength();
    }

    public String getContentType() {
        return contentType;
    }

    public BufferedReader getReader() {
        return new BufferedReader(new StringReader(new String(body, StandardCharsets.UTF_8)));
    }

    public String getProtocol() {
        return "HTTP/1.1";
    }

    public String getAuthType() {
        return null;
    }

    public String getPathTranslated() {
        return null;
    }

    public String getRemoteUser() {
        return null;
    }

    public boolean isUserInRole(String role) {
        return false;
    }

    public Principal getUserPrincipal() {
        return null;
    }

    public boolean isAsyncStarted() {
        return false;
    }

    public boolean isAsyncSupported() {
        return false;
    }

    public String getRealPath(String path) {
        return null;
    }
}

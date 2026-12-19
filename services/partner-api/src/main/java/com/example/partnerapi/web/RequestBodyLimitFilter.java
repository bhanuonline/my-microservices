package com.example.partnerapi.web;

import com.example.partnerapi.error.ErrorCode;
import com.example.partnerapi.error.Exceptions.PayloadTooLargeException;
import com.example.partnerapi.error.ProblemDetails;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Caps the size of non-multipart request bodies (OWASP API4: unrestricted resource consumption).
 *
 * <p>Tomcat limits multipart and form posts but not JSON: without this, one client can make the
 * server buffer and parse a 500 MB array. Two checks:
 * <ol>
 *   <li>A declared {@code Content-Length} over the limit is refused <b>before</b>
 *       authentication or parsing, with 413 and nothing read.</li>
 *   <li>A body with no length ({@code Transfer-Encoding: chunked}) is counted as it is read.
 *       Crossing the limit throws {@link PayloadTooLargeException} from inside the JSON parser,
 *       and that becomes the same 413 problem.</li>
 * </ol>
 * Multipart uploads are skipped: they have their own, larger limits.
 */
public class RequestBodyLimitFilter extends OncePerRequestFilter {

    private final long maxBytes;
    private final ProblemDetails problems;

    /**
     * @param maxBytes largest accepted body
     * @param problems problem writer
     */
    public RequestBodyLimitFilter(long maxBytes, ProblemDetails problems) {
        this.maxBytes = maxBytes;
        this.problems = problems;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String type = request.getContentType();
        return type != null && type.toLowerCase().startsWith(MediaType.MULTIPART_FORM_DATA_VALUE);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        long declared = request.getContentLengthLong();
        if (declared > maxBytes) {
            problems.write(ErrorCode.PAYLOAD_TOO_LARGE, message(), request, response);
            return;
        }
        chain.doFilter(declared >= 0 ? request : new Limited(request), response);
    }

    private String message() {
        return "The request body exceeds the maximum of %d bytes".formatted(maxBytes);
    }

    /** Counts bytes of a body of unknown length. */
    private final class Limited extends HttpServletRequestWrapper {
        private ServletInputStream stream;

        Limited(HttpServletRequest request) {
            super(request);
        }

        @Override
        public ServletInputStream getInputStream() throws IOException {
            if (stream == null) {
                ServletInputStream in = super.getInputStream();
                stream = new ServletInputStream() {
                    private long count;

                    @Override
                    public int read() throws IOException {
                        int b = in.read();
                        if (b >= 0) {
                            add(1);
                        }
                        return b;
                    }

                    @Override
                    public int read(byte[] buf, int off, int len) throws IOException {
                        int n = in.read(buf, off, len);
                        if (n > 0) {
                            add(n);
                        }
                        return n;
                    }

                    private void add(int n) {
                        count += n;
                        if (count > maxBytes) {
                            throw new PayloadTooLargeException(message());
                        }
                    }

                    @Override
                    public boolean isFinished() {
                        return in.isFinished();
                    }

                    @Override
                    public boolean isReady() {
                        return in.isReady();
                    }

                    @Override
                    public void setReadListener(ReadListener listener) {
                        in.setReadListener(listener);
                    }
                };
            }
            return stream;
        }
    }
}

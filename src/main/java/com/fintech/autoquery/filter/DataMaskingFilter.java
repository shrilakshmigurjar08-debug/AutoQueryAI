package com.fintech.autoquery.filter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ContentCachingResponseWrapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * Intercepts outbound HTTP responses and sanitizes sensitive PII from JSON outputs.
 */
@Component
@Order(Ordered.LOWEST_PRECEDENCE - 10)
public class DataMaskingFilter extends OncePerRequestFilter {

    private final DataMaskingService maskingService;

    public DataMaskingFilter(DataMaskingService maskingService) {
        this.maskingService = maskingService;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {

        // Skip streaming endpoints (SSE text/event-stream) as they are masked token-by-token
        String uri = request.getRequestURI();
        if (uri.contains("/stream") || uri.contains("/export/")) {
            filterChain.doFilter(request, response);
            return;
        }

        ContentCachingResponseWrapper responseWrapper = new ContentCachingResponseWrapper(response);

        try {
            filterChain.doFilter(request, responseWrapper);
        } finally {
            String contentType = responseWrapper.getContentType();
            byte[] responseData = responseWrapper.getContentAsByteArray();

            if (contentType != null && contentType.contains("application/json") && responseData.length > 0) {
                String originalBody = new String(responseData, StandardCharsets.UTF_8);
                String maskedBody = maskingService.maskString(originalBody);
                byte[] maskedBytes = maskedBody.getBytes(StandardCharsets.UTF_8);

                response.setContentLength(maskedBytes.length);
                response.getOutputStream().write(maskedBytes);
                response.getOutputStream().flush();
            } else {
                responseWrapper.copyBodyToResponse();
            }
        }
    }
}

package com.foodstore.common.error;

import com.foodstore.common.web.RequestIdFilter;
import java.net.URI;
import org.slf4j.MDC;
import org.springframework.http.ProblemDetail;

/** Builds Problem Details bodies with our extra fields ({@code code}, {@code requestId}). */
public final class ProblemFactory {

    private ProblemFactory() {
    }

    public static ProblemDetail of(ErrorCode code, String detail, String instance) {
        ProblemDetail pd = ProblemDetail.forStatusAndDetail(code.status(), detail);
        pd.setType(URI.create(code.typeUri()));
        pd.setTitle(code.title());
        if (instance != null) {
            pd.setInstance(URI.create(instance));
        }
        pd.setProperty("code", code.name());
        String requestId = MDC.get(RequestIdFilter.MDC_KEY);
        if (requestId != null) {
            pd.setProperty("requestId", requestId);
        }
        return pd;
    }
}

package com.genapp.common.error;

import java.time.Instant;
import java.util.List;

public class ErrorResponse {
    private Instant timestamp;
    private int status;
    private String error;
    private String code;
    private String message;
    private List<String> details;
    private String traceId;

    public ErrorResponse() {
        this.timestamp = Instant.now();
    }

    // getters and setters omitted for brevity
}

package com.xingxing.austin.agent.exception;

import lombok.Getter;
import org.springframework.http.HttpStatus;

@Getter
public class AgentApiException extends RuntimeException {

    private final HttpStatus status;

    public AgentApiException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }
}

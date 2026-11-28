package com.xingxing.austin.agent.controller;

import com.xingxing.austin.agent.exception.AgentApiException;
import com.xingxing.austin.common.vo.BasicResultVO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@Slf4j
@RestControllerAdvice(assignableTypes = AgentController.class)
public class AgentExceptionHandler {

    @ExceptionHandler(AgentApiException.class)
    public ResponseEntity<BasicResultVO<Void>> handleAgentException(AgentApiException exception) {
        return ResponseEntity.status(exception.getStatus())
                .body(BasicResultVO.fail(exception.getMessage()));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<BasicResultVO<Void>> handleValidation(
            MethodArgumentNotValidException exception) {
        String message = exception.getBindingResult().getFieldErrors().isEmpty()
                ? "请求参数不正确"
                : exception.getBindingResult().getFieldErrors().get(0).getDefaultMessage();
        return ResponseEntity.badRequest().body(BasicResultVO.fail(message));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<BasicResultVO<Void>> handleUnexpected(Exception exception) {
        log.error("agent_unexpected_error", exception);
        return ResponseEntity.status(500).body(BasicResultVO.fail("Agent 服务暂时不可用"));
    }
}

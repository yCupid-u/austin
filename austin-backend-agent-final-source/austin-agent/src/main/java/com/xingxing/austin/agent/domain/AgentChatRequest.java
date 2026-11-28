package com.xingxing.austin.agent.domain;

import lombok.Data;

import javax.validation.constraints.NotBlank;
import javax.validation.constraints.Pattern;
import javax.validation.constraints.Size;

@Data
public class AgentChatRequest {

    /**
     * User's natural-language question.
     */
    @NotBlank(message = "question 不能为空")
    @Size(max = 1000, message = "question 不能超过 1000 个字符")
    private String question;

    /**
     * Optional explicit message id. Supplying it is more reliable than
     * extracting an id from natural language.
     */
    @Pattern(regexp = "^[A-Za-z0-9_-]{8,128}$", message = "messageId 格式不正确")
    private String messageId;
}

package com.xingxing.austin.agent.service;

import com.xingxing.austin.agent.domain.AgentDiagnosis;
import com.xingxing.austin.common.domain.SimpleAnchorInfo;
import com.xingxing.austin.service.api.domain.TraceResponse;
import com.xingxing.austin.service.api.service.TraceService;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class MessageDiagnosisServiceTest {

    @Test
    void shouldDiagnoseChannelFailureFromLastEvent() {
        TraceService traceService = mock(TraceService.class);
        when(traceService.traceByMessageId("12345678")).thenReturn(new TraceResponse()
                .setData(Arrays.asList(
                        SimpleAnchorInfo.builder().state(10).timestamp(1000L).build(),
                        SimpleAnchorInfo.builder().state(70).timestamp(2000L).build())));

        AgentDiagnosis diagnosis = new MessageDiagnosisService(traceService).diagnose("12345678");

        assertEquals("CHANNEL_FAILED", diagnosis.getCurrentStage());
        assertEquals("CONFIRMED", diagnosis.getConfidence());
        assertEquals(2, diagnosis.getTimeline().size());
        assertTrue(diagnosis.getConclusion().contains("渠道失败"));
    }

    @Test
    void shouldReturnNotFoundWhenTraceIsEmpty() {
        TraceService traceService = mock(TraceService.class);
        when(traceService.traceByMessageId("87654321")).thenReturn(new TraceResponse());

        AgentDiagnosis diagnosis = new MessageDiagnosisService(traceService).diagnose("87654321");

        assertEquals("NOT_FOUND", diagnosis.getCurrentStage());
        assertEquals("UNKNOWN", diagnosis.getConfidence());
    }
}

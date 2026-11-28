package com.xingxing.austin.service.api.service;

import com.xingxing.austin.service.api.domain.TraceResponse;

/**
 * 链路查询接口
 *
 * @Date: 2023/7/13 13:35
 * @Description: TraceService
 * @Version 1.0.0
 */
public interface TraceService {

    /**
     * 基于消息 ID 查询 链路结果
     *
     * @param messageId
     * @return
     */
    TraceResponse traceByMessageId(String messageId);
}

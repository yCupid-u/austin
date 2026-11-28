package com.xingxing.austin.handler.deduplication.service;


import com.xingxing.austin.handler.deduplication.DeduplicationParam;

/**
 * @date 2022/1/18
 */
public interface DeduplicationService {

    /**
     * 去重
     *
     * @param param
     */
    void deduplication(DeduplicationParam param);
}

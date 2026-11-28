package com.xingxing.austin.handler.handler;

import com.xingxing.austin.common.domain.RecallTaskInfo;
import com.xingxing.austin.common.domain.TaskInfo;

/**
 * 消息处理器
 */
public interface Handler {

    /**
     * 处理器
     *
     * @param taskInfo
     */
    void doHandler(TaskInfo taskInfo);

    /**
     * 撤回消息
     *
     * @param recallTaskInfo
     * @return
     */
    void recall(RecallTaskInfo recallTaskInfo);

}

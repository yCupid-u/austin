package com.xingxing.austin.support.mq.eventbus;


import com.xingxing.austin.common.domain.RecallTaskInfo;
import com.xingxing.austin.common.domain.TaskInfo;

import java.util.List;

/**
 * 监听器
 */
public interface EventBusListener {


    /**
     * 消费消息
     *
     * @param lists
     */
    void consume(List<TaskInfo> lists);

    /**
     * 撤回消息
     *
     * @param recallTaskInfo
     */
    void recall(RecallTaskInfo recallTaskInfo);
}

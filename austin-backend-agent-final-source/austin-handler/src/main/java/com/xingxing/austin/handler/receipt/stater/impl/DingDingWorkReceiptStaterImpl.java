package com.xingxing.austin.handler.receipt.stater.impl;

import com.xingxing.austin.common.constant.CommonConstant;
import com.xingxing.austin.common.enums.ChannelType;
import com.xingxing.austin.handler.handler.impl.DingDingWorkNoticeHandler;
import com.xingxing.austin.handler.receipt.stater.ReceiptMessageStater;
import com.xingxing.austin.support.dao.ChannelAccountDao;
import com.xingxing.austin.support.domain.ChannelAccount;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;

/**
 * 拉取 钉钉工作消息的回执 内容 【未完成】
 *
 */
public class DingDingWorkReceiptStaterImpl implements ReceiptMessageStater {

    @Autowired
    private DingDingWorkNoticeHandler workNoticeHandler;

    @Autowired
    private ChannelAccountDao channelAccountDao;

    @Override
    public void start() {
        List<ChannelAccount> accountList = channelAccountDao.findAllByIsDeletedEqualsAndSendChannelEquals(CommonConstant.FALSE, ChannelType.DING_DING_WORK_NOTICE.getCode());
        for (ChannelAccount channelAccount : accountList) {
            workNoticeHandler.pull(channelAccount.getId());
        }
    }
}

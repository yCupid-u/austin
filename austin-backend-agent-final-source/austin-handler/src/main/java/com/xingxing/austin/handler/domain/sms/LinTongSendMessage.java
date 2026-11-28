package com.xingxing.austin.handler.domain.sms;

import lombok.Builder;
import lombok.Data;

/**
 * <span>Form File</span>
 * <p>Description</p>
 * <p>Company:QQ 752340543</p>
 *
 * @version v1.0.0
 * @DATE 2022/11/24-15:58
 * @Description
 * @see com.xingxing.austin.handler.domain.sms austin
 */
@Data
@Builder
public class LinTongSendMessage {
    String phone;
    String content;
}

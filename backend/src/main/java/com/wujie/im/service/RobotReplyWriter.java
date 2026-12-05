package com.wujie.im.service;

import cn.hutool.json.JSONUtil;
import com.wujie.im.service.ai.AiCallBilling;
import com.wujie.im.service.growth.AiCreditRequests;
import com.wujie.im.service.growth.RewardTasks;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;

@Service
@RequiredArgsConstructor
public class RobotReplyWriter {
    private final MessageService messages;
    private final AiCreditRequests credits;
    private final RewardTasks tasks;

    @Transactional(isolation = org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    public void save(long robotUser, long conversation, long requester, String streamId, Long source,
                     AiCallBilling.Response reply, boolean validKind, String reason) {
        var metadata = new LinkedHashMap<String, String>();
        metadata.put("clientMsgId", streamId);
        if (reason != null) metadata.put("aiErrorReason", reason);
        var message = messages.sendMessage(robotUser, conversation, reply.text(), "AI", JSONUtil.toJsonStr(metadata));
        if (reply.requestId() != null) {
            credits.linkReply(reply.requestId(), message.getId());
            if (validKind && reply.completed() && source != null) tasks.validChat(reply.requestId(), requester, source, message.getId());
        }
    }
}

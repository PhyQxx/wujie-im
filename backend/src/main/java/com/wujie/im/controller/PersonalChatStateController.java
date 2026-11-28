package com.wujie.im.controller;

import com.wujie.im.common.Result;
import com.wujie.im.exception.BusinessException;
import com.wujie.im.service.PersonalChatStateService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/conversation/personal-state")
@RequiredArgsConstructor
public class PersonalChatStateController {
    private final PersonalChatStateService state;

    public record SyncRequest(List<PersonalChatStateService.Change> changes) {}

    @PostMapping("/sync")
    public Result<PersonalChatStateService.Snapshot> sync(@RequestBody SyncRequest body, HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("userId");
        if (userId == null) throw BusinessException.unauthorized("请先登录");
        return Result.success(state.sync(userId, body.changes()));
    }
}

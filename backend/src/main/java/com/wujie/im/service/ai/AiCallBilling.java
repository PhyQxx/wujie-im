package com.wujie.im.service.ai;

import com.wujie.im.exception.BusinessException;
import com.wujie.im.service.growth.AiCreditRequests;
import com.wujie.im.service.growth.AiCreditRequests.Kind;
import com.wujie.im.service.growth.AiCreditRequests.State;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.UUID;

@Slf4j
@Component
public class AiCallBilling {
    private final AiCreditRequests credits;
    private final AiUsageService usage;

    public AiCallBilling(AiCreditRequests credits, AiUsageService usage) {
        this.credits = credits;
        this.usage = usage;
    }

    public record Response(String text, Long requestId, boolean completed) {}

    public record Context(Kind kind, String key, Long sourceMessage, String inputScope) {
        public static Context forClient(Kind kind, String key, Long sourceMessage, String scope) {
            if (key == null) key = UUID.randomUUID().toString();
            if (!key.matches("[A-Za-z0-9:_-]{1,64}")) throw BusinessException.badRequest("AI 请求编号无效");
            return new Context(kind, key, sourceMessage, scope);
        }
    }

    Call start(long user, Context context, String input) {
        if (credits == null || !credits.enabled()) return new Call(user, null, usage.reserve(user));
        var request = credits.reserve(user, context.kind(), context.key(),
                context.inputScope().length() + ":" + context.inputScope() + input, context.sourceMessage());
        return new Call(user, request, null);
    }

    final class Call {
        private final long user;
        private final AiCreditRequests.Request request;
        private LocalDate date;
        private final long started = System.nanoTime();
        private boolean dispatched;

        private Call(long user, AiCreditRequests.Request request, LocalDate date) {
            this.user = user;
            this.request = request;
            this.date = date;
        }

        Response replay() {
            if (request == null || request.created()) return null;
            if (request.reply() != null) return response(request.reply(), request.state() == State.COMPLETED);
            throw new BusinessException(409, "该 AI 请求已受理或已处理", "AI_REQUEST_REPLAY");
        }

        void dispatch() {
            if (request == null) return;
            if (!credits.dispatch(request)) throw new BusinessException(409, "该 AI 请求已结束", "AI_REQUEST_REPLAY");
            dispatched = true;
            try { date = usage.recordRequest(user); }
            catch (RuntimeException e) { log.warn("Failed to record AI usage for request {}", request.id()); }
        }

        Response response(String text, boolean completed) {
            return new Response(text, request == null ? null : request.id(), completed);
        }

        void finish(State state, String reply, long tokens) {
            if (request != null) {
                if (dispatched) credits.finish(request, state, reply);
                else credits.refund(request);
            }
            if (date != null) {
                try { usage.finish(user, date, state == State.COMPLETED, tokens, (System.nanoTime() - started) / 1_000_000); }
                catch (RuntimeException e) { log.warn("Failed to record AI completion metrics"); }
            }
        }
    }
}

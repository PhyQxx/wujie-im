package com.wujie.im.service.ai;

import com.wujie.im.entity.AiConfig;
import com.wujie.im.exception.BusinessException;
import com.wujie.im.service.growth.AiCreditRequests;
import com.wujie.im.service.growth.AiCreditRequests.Kind;
import com.wujie.im.service.growth.AiCreditRequests.State;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@Slf4j
@Component
public class AiCallBilling {
    private final AiCreditRequests credits;
    private final AiUsageService usage;
    private final AiRequestLogService requestLogs;

    public AiCallBilling(AiCreditRequests credits, AiUsageService usage, AiRequestLogService requestLogs) {
        this.credits = credits;
        this.usage = usage;
        this.requestLogs = requestLogs;
    }

    public record Response(String text, Long requestId, boolean completed) {}

    public record Context(Kind kind, String key, Long sourceMessage, String inputScope) {
        public static Context forClient(Kind kind, String key, Long sourceMessage, String scope) {
            if (key == null) key = UUID.randomUUID().toString();
            if (!key.matches("[A-Za-z0-9:_-]{1,64}")) throw BusinessException.badRequest("AI 请求编号无效");
            return new Context(kind, key, sourceMessage, scope);
        }
    }

    /** 调用方手里已有的模型配置摘要，仅用于请求日志，不参与计费。 */
    public record RequestSpec(Long configId, String provider, String model, String systemPrompt, int historySize) {
        public static final RequestSpec EMPTY = new RequestSpec(null, null, null, null, 0);

        /** 取实际发送给模型的配置（人设注入后的 config）与随请求携带的历史条数。 */
        public static RequestSpec of(AiConfig config, List<String> history) {
            int size = history == null ? 0 : history.size();
            if (config == null) return new RequestSpec(null, null, null, null, size);
            return new RequestSpec(config.getId(), config.getProvider(), config.getModel(), config.getSystemPrompt(), size);
        }
    }

    Call start(long user, Context context, String input, RequestSpec spec) {
        RequestSpec resolved = spec == null ? RequestSpec.EMPTY : spec;
        if (credits == null || !credits.enabled()) {
            return new Call(user, context, input, resolved, null, usage.reserve(user));
        }
        var request = credits.reserve(user, context.kind(), context.key(),
                context.inputScope().length() + ":" + context.inputScope() + input, context.sourceMessage());
        return new Call(user, context, input, resolved, request, null);
    }

    final class Call {
        private final long user;
        private final Context context;
        private final String input;
        private final RequestSpec spec;
        private final AiCreditRequests.Request request;
        private LocalDate date;
        private final long started = System.nanoTime();
        private boolean dispatched;

        private Call(long user, Context context, String input, RequestSpec spec, AiCreditRequests.Request request, LocalDate date) {
            this.user = user;
            this.context = context;
            this.input = input;
            this.spec = spec;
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
            finish(state, reply, tokens, null);
        }

        void finish(State state, String reply, long tokens, String error) {
            long durationMs = (System.nanoTime() - started) / 1_000_000;
            if (request != null) {
                if (dispatched) credits.finish(request, state, reply);
                else credits.refund(request);
            }
            if (date != null) {
                try { usage.finish(user, date, state == State.COMPLETED, tokens, durationMs); }
                catch (RuntimeException e) { log.warn("Failed to record AI completion metrics"); }
            }
            record(state, reply, tokens, durationMs, error);
        }

        private void record(State state, String reply, long tokens, long durationMs, String error) {
            if (requestLogs == null) return;
            try {
                requestLogs.record(new AiRequestLogService.Entry(user, context.kind().name(), context.inputScope(),
                        context.sourceMessage(), spec.configId(), spec.provider(), spec.model(), status(state), error,
                        durationMs, tokens, spec.historySize(), spec.systemPrompt(), input, reply));
            } catch (RuntimeException e) {
                log.warn("Failed to record AI request log: kind={} userId={}", context.kind(), user);
            }
        }

        private static String status(State state) {
            if (state == null) return State.FAILED.name();
            return switch (state) {
                case COMPLETED, STOPPED, TIMED_OUT, FAILED -> state.name();
                default -> State.FAILED.name();
            };
        }
    }
}

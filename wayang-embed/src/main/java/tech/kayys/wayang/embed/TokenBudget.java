package tech.kayys.wayang.embed;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;

/**
 * A cap on the model tokens a release spends per UTC day ({@code WAYANG_LLM_DAILY_TOKENS}; unset or 0 means no cap). Checked before every model
 * call and charged after it with what the provider reported (an estimate of one token per four characters when it reported nothing). A call
 * already in flight may overshoot the cap once. In memory and per process: a restart starts the day at zero.
 */
public final class TokenBudget {

    private final long limit;
    private final Clock clock;
    private final String whose;
    private LocalDate day;
    private long used;

    public TokenBudget(long limit, Clock clock) {
        this(limit, clock, "");
    }

    /** @param whose how the limit is worded in the refusal, e.g. " for this tenant" (never a tenant name) */
    private TokenBudget(long limit, Clock clock, String whose) {
        this.limit = Math.max(0, limit);
        this.clock = clock;
        this.whose = whose;
    }

    /** A cap for one tenant ({@code WAYANG_LLM_TENANT_DAILY_TOKENS}); its refusal says "for this tenant" and never names the tenant. */
    public static TokenBudget forTenant(long limit, Clock clock) {
        return new TokenBudget(limit, clock, " for this tenant");
    }

    /** The tenant cap for a setting such as "50000", or no cap when absent; @throws IllegalArgumentException when it is not a number */
    public static long parseTenantLimit(String setting) {
        if (setting == null || setting.isBlank()) {
            return 0;
        }
        try {
            return Math.max(0, Long.parseLong(setting.strip()));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("WAYANG_LLM_TENANT_DAILY_TOKENS must be a whole number of tokens");
        }
    }

    /** @return the budget for a setting such as "200000", or one with no cap when the setting is absent; @throws IllegalArgumentException when it is not a number */
    public static TokenBudget parse(String setting, Clock clock) {
        if (setting == null || setting.isBlank()) {
            return new TokenBudget(0, clock);
        }
        try {
            return new TokenBudget(Long.parseLong(setting.strip()), clock);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("WAYANG_LLM_DAILY_TOKENS must be a whole number of tokens");
        }
    }

    private void roll() {
        LocalDate today = LocalDate.now(clock.withZone(ZoneOffset.UTC));
        if (!today.equals(day)) {
            day = today;
            used = 0;
        }
    }

    /** @throws IllegalStateException when today's cap is used up */
    public synchronized void check() {
        roll();
        if (limit > 0 && used >= limit) {
            throw new IllegalStateException("The daily limit of " + limit + " model tokens" + whose + " is used up; it resets at 00:00 UTC");
        }
    }

    public synchronized void charge(long tokens) {
        roll();
        used += Math.max(0, tokens);
    }

    public synchronized long usedToday() {
        roll();
        return used;
    }
}

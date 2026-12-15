package com.ultimatecpvp.bot.action;

import com.ultimatecpvp.bot.CpvpBot;

public interface BotAction {
    /**
     * Evaluates action priority score based on current perception.
     * Higher score takes precedence.
     */
    double evaluate(CpvpBot bot);

    /**
     * Executes the action for the current tick.
     * Returns true if action is executing/continuing.
     */
    boolean execute(CpvpBot bot);
}

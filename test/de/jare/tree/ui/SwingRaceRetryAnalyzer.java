/*
 * Copyright (c) 2026, Janusch Rentenatus. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v2.0 which
 * accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v20.html
 */
package de.jare.tree.ui;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.testng.IRetryAnalyzer;
import org.testng.ITestResult;

/**
 * Retry analyzer for the known Swing EDT races (shared event queue, 200 ms parse-refresh timers
 * of other test classes): a failed run is retried up to {@link #MAX_RETRIES} times before it
 * counts as a real failure. The counters are static and keyed by test name, so TestNG's
 * analyzer instantiation does not matter.
 *
 * @author Janusch Rentenatus
 */
public class SwingRaceRetryAnalyzer implements IRetryAnalyzer {

    public static final int MAX_RETRIES = 3;

    private static final Map<String, Integer> ATTEMPTS = new ConcurrentHashMap<>();

    @Override
    public boolean retry(ITestResult result) {
        final int attempt = ATTEMPTS.merge(result.getName(), 1, Integer::sum);
        if (attempt <= MAX_RETRIES) {
            System.out.println("[SwingRaceRetry] retry " + attempt + "/" + MAX_RETRIES
                    + " for " + result.getName());
            return true;
        }
        return false;
    }
}

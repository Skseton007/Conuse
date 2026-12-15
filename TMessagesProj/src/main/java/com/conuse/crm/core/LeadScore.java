/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.crm.core;

/** Hot-lead score 0..100: repeat messages, price and payment questions, how recent they wrote. */
public final class LeadScore {

    private LeadScore() {
    }

    /**
     * @param incoming   messages the person sent
     * @param priceAsks  messages asking about price
     * @param payAsks    messages about payment
     * @param daysSinceIn days since their last message (-1 never)
     */
    public static int score(int incoming, int priceAsks, int payAsks, int daysSinceIn, boolean payPending,
                            boolean purchased, boolean refused, boolean blocked) {
        if (purchased || refused || blocked) {
            return 0;
        }
        int s = Math.min(25, incoming * 2);
        s += Math.min(30, priceAsks * 15);
        s += Math.min(30, payAsks * 15);
        if (payPending) {
            s += 15;
        }
        if (daysSinceIn >= 0) {
            if (daysSinceIn <= 1) {
                s += 15;
            } else if (daysSinceIn <= 3) {
                s += 10;
            } else if (daysSinceIn <= 7) {
                s += 5;
            } else if (daysSinceIn > 60) {
                s -= 15;
            }
        }
        return Math.max(0, Math.min(100, s));
    }
}

/*
 * Conuse - unofficial Telegram client. Licensed under GNU GPL v. 2 or later (see LICENSE).
 */

package com.conuse.update;

import android.app.job.JobParameters;
import android.app.job.JobService;

/** Once-a-day quiet update check (see {@link Updates#schedule}). Only updates the badge state. */
public class UpdateCheckJob extends JobService {

    @Override
    public boolean onStartJob(JobParameters params) {
        Updates.checkInBackground(() -> jobFinished(params, false));
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        return false;
    }
}

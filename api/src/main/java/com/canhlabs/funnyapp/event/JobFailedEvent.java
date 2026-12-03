package com.canhlabs.funnyapp.event;

import com.canhlabs.funnyapp.enums.JobTrigger;

/**
 * Published when a scheduled job run ends FAILED. {@code error} is the masked one-line text stored in
 * {@code job_run.error} (no secrets, no stack trace), or null.
 */
public record JobFailedEvent(String jobName, JobTrigger trigger, String error) {
}

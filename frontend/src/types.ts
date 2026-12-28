export const statuses = ['SCHEDULED','QUEUED','RUNNING','RETRY_WAIT','SUCCEEDED','FAILED','CANCELLED'] as const;
export const jobTypes = ['WORD_COUNT','CHECKSUM','REPORT','WAIT','FAIL_ONCE','FAIL_ALWAYS'] as const;
export type Status = typeof statuses[number];
export type JobType = typeof jobTypes[number];
export interface Job {
  id: string; name: string; type: JobType; payload: unknown; priority: number; status: Status;
  maxAttempts: number; attempts: number; createdAt: string; updatedAt: string; nextRunAt: string;
  queuedAt?: string; startedAt?: string; finishedAt?: string; workerId?: string; result?: unknown; error?: string;
}
export interface JobPage { items: Job[]; total: number; page: number; size: number }
export interface JobLog { id: number; createdAt: string; level: string; message: string }
export type Stats = Record<Status | 'TOTAL', number>;
export interface CreateJob { name: string; type: JobType; payload: unknown; priority: number; maxAttempts: number; runAt?: string }
export const statusLabel: Record<Status,string> = {
  SCHEDULED:'Scheduled', QUEUED:'Queued', RUNNING:'Running', RETRY_WAIT:'Retry wait', SUCCEEDED:'Succeeded', FAILED:'Failed', CANCELLED:'Cancelled'
};
export const typeLabel: Record<JobType,string> = {
  WORD_COUNT:'Word count', CHECKSUM:'SHA-256 checksum', REPORT:'Numeric report', WAIT:'Timed wait',
  FAIL_ONCE:'Transient failure demo', FAIL_ALWAYS:'Permanent failure demo'
};
export const samplePayload: Record<JobType,unknown> = {
  WORD_COUNT:{text:'TaskForge processes background work reliably.'},
  CHECKSUM:{text:'TaskForge'}, REPORT:{values:[12,18,32,7,21]}, WAIT:{milliseconds:3000}, FAIL_ONCE:{}, FAIL_ALWAYS:{}
};

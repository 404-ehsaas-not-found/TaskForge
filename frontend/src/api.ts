import type { CreateJob, Job, JobLog, JobPage, JobType, Stats, Status } from './types';

async function request<T>(path: string, options?: RequestInit): Promise<T> {
  const response = await fetch('/api' + path, {
    ...options,
    headers: {
  'Content-Type': 'application/json',
  'X-TaskForge-Request': '1',
  ...options?.headers,
},
  });
  if (!response.ok) {
    let detail = `Request failed (${response.status})`;
    try { const problem = await response.json(); detail = problem.detail || problem.message || detail; } catch { /* proxy may return HTML */ }
    throw new Error(detail);
  }
  return response.json() as Promise<T>;
}
export const api = {
  list: (status: Status | '', type: JobType | '', search: string, page: number, signal?: AbortSignal) => {
    const query = new URLSearchParams({page: String(page), size:'12'});
    if (status) query.set('status', status);
    if (type) query.set('type', type);
    if (search.trim()) query.set('search', search.trim());
    return request<JobPage>('/jobs?' + query, {signal});
  },
  stats: (signal?: AbortSignal) => request<Stats>('/jobs/stats', {signal}),
  job: (id: string, signal?: AbortSignal) => request<Job>('/jobs/' + id, {signal}),
  logs: (id: string, signal?: AbortSignal) => request<JobLog[]>('/jobs/' + id + '/logs', {signal}),
  create: (job: CreateJob, key: string) => request<Job>('/jobs', {
    method:'POST', body:JSON.stringify(job), headers:{'Idempotency-Key':key},
  }),
  action: (id:string, action:'cancel'|'retry') => request<Job>('/jobs/' + id + '/' + action, {method:'POST'}),
};

import { useEffect, useRef, useState } from 'react';
import type { FormEvent } from 'react';
import { api } from './api';
import { jobTypes, statuses, statusLabel, typeLabel, samplePayload } from './types';
import type { Job, JobLog, JobPage, JobType, Stats, Status } from './types';

const formatDate = (value?: string) => value ? new Date(value).toLocaleString(undefined, {month:'short',day:'numeric',hour:'2-digit',minute:'2-digit',second:'2-digit'}) : '—';
const pretty = (value: unknown) => JSON.stringify(value, null, 2);
const errorText = (e: unknown) => e instanceof Error ? e.message : 'Unexpected error';
const defaultStats = Object.fromEntries([...statuses, 'TOTAL'].map(s=>[s,0])) as Stats;
const emptyPage: JobPage = {items:[],total:0,page:0,size:12};

function StatusBadge({status}: {status: Status}) {
  return <span className={'status status-'+status.toLowerCase()}><span className="dot"/>{statusLabel[status]}</span>;
}

export function App() {
  const [status,setStatus] = useState<Status|''>('');
  const [type,setType] = useState<JobType|''>('');
  const [search,setSearch] = useState('');
  const [page,setPage] = useState(0);
  const [data,setData] = useState<JobPage>(emptyPage);
  const [stats,setStats] = useState<Stats>(defaultStats);
  const [error,setError] = useState('');
  const [online,setOnline] = useState(false);
  const [loaded,setLoaded] = useState(false);
  const [showCreate,setShowCreate] = useState(false);
  const [selected,setSelected] = useState<string|null>(null);
  const [refresh,setRefresh] = useState(0);

  useEffect(()=>{
    let stopped = false;
    let timer: ReturnType<typeof setTimeout>;
    let controller: AbortController;
    async function load() {
      controller = new AbortController();
      try {
        const [next,counts] = await Promise.all([api.list(status,type,search,page,controller.signal),api.stats(controller.signal)]);
        if (!stopped) {
          setData(next);setStats(counts);setOnline(true);setError('');setLoaded(true);
          if (page>0 && next.items.length===0 && next.total>0) setPage(Math.max(0,Math.ceil(next.total/next.size)-1));
        }
      } catch(e) { if (!stopped) {setError(errorText(e));setOnline(false);setLoaded(true);} }
      finally { if (!stopped) timer=setTimeout(load,2000); }
    }
    void load();
    return ()=>{stopped=true;controller?.abort();clearTimeout(timer);};
  },[status,type,search,page,refresh]);

  const selectStatus = (s: Status|'')=>{setStatus(s);setPage(0);};
  const totalPages = Math.max(1, Math.ceil(data.total/data.size));
  const reset = ()=>{setStatus('');setType('');setSearch('');setPage(0);};
  const cards: {label:string;value:number;sub:string;cls:string;filter:Status|''}[] = [
    {label:'Total jobs',value:stats.TOTAL,sub:'All recorded jobs',cls:'total',filter:''},
    {label:'Running',value:stats.RUNNING,sub:'Executing on workers',cls:'running',filter:'RUNNING'},
    {label:'Succeeded',value:stats.SUCCEEDED,sub:'Completed successfully',cls:'success',filter:'SUCCEEDED'},
    {label:'Failed',value:stats.FAILED,sub:'Attempts exhausted',cls:'failure',filter:'FAILED'},
  ];

  return <div className="layout">
    <aside className="sidebar">
      <div className="brand"><div className="logo">TF</div><div><strong>TaskForge</strong><small>Job operations</small></div></div>
      <div className="nav-label">WORKSPACE</div>
      <button className={'nav-item '+(!status?'active':'')} onClick={reset}><span className="nav-icon">▦</span> Overview</button>
      <div className="nav-label status-heading">JOB STATUS</div>
      {statuses.map(s=><button key={s} className={'nav-item status-nav '+(status===s?'active':'')} onClick={()=>selectStatus(s)}><span className={'nav-dot status-'+s.toLowerCase()}/>{statusLabel[s]}<span className="nav-count">{stats[s]}</span></button>)}
      <div className="sidebar-footer"><div className={'connection '+(online?'connected':'')}><span className="dot"/>{online?'API connected':'API unavailable'}</div><small>Local development workspace</small></div>
    </aside>
    <main>
      <header className="topbar"><div><p className="eyebrow">OPERATIONS / JOBS</p><h1>Job overview</h1><p className="muted">Schedule, monitor and recover background jobs.</p></div><button className="primary" onClick={()=>setShowCreate(true)}>＋ Create job</button></header>
      {error && <div className="banner" role="alert"><strong>Unable to reach TaskForge.</strong> {error}. Check that the backend is running. <button className="text-button" onClick={()=>setRefresh(x=>x+1)}>Retry</button></div>}
      <section className="cards" aria-label="Job statistics">
        {cards.map(c=><button key={c.label} className={'stat-card '+c.cls} onClick={()=>selectStatus(c.filter)}><span className="stat-label">{c.label}</span><strong>{loaded?c.value:'—'}</strong><small>{c.sub}</small></button>)}
      </section>
      <div className="pipeline"><div><span className="pipeline-dot scheduled"/><strong>{stats.SCHEDULED}</strong> Scheduled</div><div><span className="pipeline-dot queued"/><strong>{stats.QUEUED}</strong> Queued</div><div><span className="pipeline-dot retry"/><strong>{stats.RETRY_WAIT}</strong> Waiting to retry</div><span className="pipeline-spacer"/><span className="refresh-indicator"><span className={online?'pulse':'dot'}/> Auto refresh · 2s</span></div>
      <section className="panel">
        <div className="panel-head"><div><h2>Jobs</h2><p className="muted">{data.total} {data.total===1?'job':'jobs'} matching filters</p></div><button className="secondary" onClick={()=>setRefresh(x=>x+1)}>↻ Refresh</button></div>
        <div className="filters">
          <label className="search"><span>⌕</span><input aria-label="Search jobs" placeholder="Search name or job ID" value={search} maxLength={120} onChange={e=>{setSearch(e.target.value);setPage(0);}}/></label>
          <select aria-label="Status" value={status} onChange={e=>selectStatus(e.target.value as Status|'')}><option value="">All statuses</option>{statuses.map(s=><option key={s} value={s}>{statusLabel[s]}</option>)}</select>
          <select aria-label="Job type" value={type} onChange={e=>{setType(e.target.value as JobType|'');setPage(0);}}><option value="">All types</option>{jobTypes.map(t=><option key={t} value={t}>{typeLabel[t]}</option>)}</select>
          {(status||type||search)&&<button className="text-button" onClick={reset}>Clear filters</button>}
        </div>
        <div className="table-scroll"><table><thead><tr><th>Job / ID</th><th>Type</th><th>Status</th><th>Priority</th><th>Attempts</th><th>Created</th><th></th></tr></thead><tbody>
          {data.items.map(j=><tr key={j.id}>
            <td><button className="job-link" onClick={()=>setSelected(j.id)}>{j.name}</button><small className="job-id">{j.id.slice(0,12)}…</small></td>
            <td>{typeLabel[j.type]}</td><td><StatusBadge status={j.status}/></td><td><span className={'priority '+(j.priority>=7?'high':'')}>{j.priority}</span></td>
            <td>{j.attempts} / {j.maxAttempts}</td><td className="date">{formatDate(j.createdAt)}</td><td><button className="view-button" aria-label={'View '+j.name} onClick={()=>setSelected(j.id)}>View ›</button></td>
          </tr>)}
        </tbody></table></div>
        {!data.items.length && <div className="empty"><div className="empty-icon">▤</div><h3>{!loaded?'Loading jobs…':status||type||search?'No matching jobs':'No jobs yet'}</h3><p>{!loaded?'Connecting to the API.':status||type||search?'Adjust filters to find other jobs.':'Create your first job to see TaskForge in action.'}</p>{loaded&&!status&&!type&&!search&&<button className="primary" onClick={()=>setShowCreate(true)}>＋ Create your first job</button>}</div>}
        <div className="pagination"><span>Page {page+1} of {totalPages}</span><div><button className="secondary" disabled={page===0} onClick={()=>setPage(x=>x-1)}>‹ Previous</button><button className="secondary" disabled={page+1>=totalPages} onClick={()=>setPage(x=>x+1)}>Next ›</button></div></div>
      </section>
      <footer className="footer">TaskForge · PostgreSQL, RabbitMQ & Redis · Jobs are executed by independent workers</footer>
    </main>
    {showCreate&&<CreateDialog onClose={()=>setShowCreate(false)} onCreated={j=>{setShowCreate(false);reset();setSelected(j.id);setRefresh(x=>x+1);}}/>}
    {selected&&<JobDetails id={selected} onClose={()=>setSelected(null)} onChange={()=>setRefresh(x=>x+1)}/>}
  </div>;
}

function Dialog({title,subtitle,onClose,children}: {title:string;subtitle:string;onClose:()=>void;children:React.ReactNode}) {
  const ref=useRef<HTMLDialogElement>(null);
  useEffect(()=>{ref.current?.showModal();},[]);
  return <dialog ref={ref} className="drawer" onCancel={e=>{e.preventDefault();onClose();}} onClick={e=>{if(e.target===ref.current)onClose();}}>
    <div className="drawer-content"><header className="drawer-header"><div><h2>{title}</h2><p className="muted">{subtitle}</p></div><button className="close" onClick={onClose} aria-label="Close dialog">×</button></header>{children}</div>
  </dialog>;
}

function CreateDialog({onClose,onCreated}:{onClose:()=>void;onCreated:(j:Job)=>void}) {
  const [name,setName]=useState('');
  const [type,setType]=useState<JobType>('WORD_COUNT');
  const [payload,setPayload]=useState(pretty(samplePayload.WORD_COUNT));
  const [priority,setPriority]=useState(5);
  const [attempts,setAttempts]=useState(3);
  const [when,setWhen]=useState('');
  const [busy,setBusy]=useState(false);
  const [error,setError]=useState('');
  const request=useRef<{body:string;key:string}|null>(null);

  async function submit(e:FormEvent) {
    e.preventDefault();setError('');setBusy(true);
    try {
      const parsed:unknown=JSON.parse(payload);
      const body={name:name.trim(),type,payload:parsed,priority,maxAttempts:attempts,...(when?{runAt:new Date(when).toISOString()}:{})};
      const serialized=JSON.stringify(body);
      if (!request.current || request.current.body!==serialized) request.current={body:serialized,key:crypto.randomUUID()};
      const j=await api.create(body,request.current.key);
      onCreated(j);
    } catch(e) {setError(errorText(e));} finally {setBusy(false);}
  }
  return <Dialog title="Create a job" subtitle="Submit a task for immediate or scheduled execution." onClose={onClose}>
    <form className="job-form" onSubmit={submit}>
      {error&&<p role="alert" className="form-error">{error}</p>}
      <label>Job name<input required maxLength={120} value={name} onChange={e=>setName(e.target.value)} placeholder="e.g. Generate weekly report"/></label>
      <label>Task type<select value={type} onChange={e=>{const t=e.target.value as JobType;setType(t);setPayload(pretty(samplePayload[t]));}}>{jobTypes.map(t=><option key={t} value={t}>{typeLabel[t]}</option>)}</select></label>
      <label>Payload (JSON)<textarea required rows={8} spellCheck={false} value={payload} onChange={e=>setPayload(e.target.value)} maxLength={16000}/><small className="muted">An example payload is provided when you choose a task type.</small></label>
      <div className="form-grid"><label>Priority (0–9)<input required type="number" min={0} max={9} value={priority} onChange={e=>setPriority(Number(e.target.value))}/></label><label>Maximum attempts<input required type="number" min={1} max={5} value={attempts} onChange={e=>setAttempts(Number(e.target.value))}/></label></div>
      <label>Schedule for (optional)<input type="datetime-local" value={when} onChange={e=>setWhen(e.target.value)}/><small className="muted">Your local time. Leave empty to run as soon as possible.</small></label>
      <div className="form-actions"><button type="button" className="secondary" onClick={onClose} disabled={busy}>Cancel</button><button type="submit" className="primary" disabled={busy}>{busy?'Submitting…':'Submit job'}</button></div>
    </form>
  </Dialog>;
}

function JobDetails({id,onClose,onChange}:{id:string;onClose:()=>void;onChange:()=>void}) {
  const [job,setJob]=useState<Job|null>(null);
  const [logs,setLogs]=useState<JobLog[]>([]);
  const [error,setError]=useState('');
  const [actionError,setActionError]=useState('');
  const [busy,setBusy]=useState(false);
  const [refresh,setRefresh]=useState(0);
  useEffect(()=>{
    let stopped=false;
    let timer:ReturnType<typeof setTimeout>;
    let controller:AbortController;
    async function load(){
      controller=new AbortController();
      try {
        const [j,l]=await Promise.all([api.job(id,controller.signal),api.logs(id,controller.signal)]);
        if(!stopped){setJob(j);setLogs(l);setError('');}
      }catch(e){if(!stopped)setError(errorText(e));}
      finally{if(!stopped)timer=setTimeout(load,1500);}
    }
    void load();
    return()=>{stopped=true;controller?.abort();clearTimeout(timer);};
  },[id,refresh]);
  async function action(name:'cancel'|'retry'){
    setBusy(true);setActionError('');
    try{setJob(await api.action(id,name));setRefresh(x=>x+1);onChange();}
    catch(e){setActionError(errorText(e));}finally{setBusy(false);}
  }
  const cancelAllowed=job&&['SCHEDULED','QUEUED','RETRY_WAIT'].includes(job.status);
  const retryAllowed=job&&['FAILED','CANCELLED'].includes(job.status);
  return <Dialog title={job?.name||'Job details'} subtitle={id} onClose={onClose}>
    {error&&<p className="form-error" role="alert">{error}</p>}
    {actionError&&<p className="form-error" role="alert">{actionError}</p>}
    {!job?<p className="muted">Loading details…</p>:<>
      <div className="detail-actions"><StatusBadge status={job.status}/><div>{cancelAllowed&&<button className="danger" disabled={busy} onClick={()=>void action('cancel')}>Cancel job</button>}{retryAllowed&&<button className="primary" disabled={busy} onClick={()=>void action('retry')}>Retry job</button>}</div></div>
      <dl className="detail-grid">
        <div><dt>Type</dt><dd>{typeLabel[job.type]}</dd></div><div><dt>Priority</dt><dd>{job.priority}</dd></div>
        <div><dt>Attempts</dt><dd>{job.attempts} / {job.maxAttempts}</dd></div><div><dt>Worker</dt><dd>{job.workerId||'Not assigned'}</dd></div>
        <div><dt>Created</dt><dd>{formatDate(job.createdAt)}</dd></div><div><dt>Eligible at</dt><dd>{formatDate(job.nextRunAt)}</dd></div>
        <div><dt>Started</dt><dd>{formatDate(job.startedAt)}</dd></div><div><dt>Finished</dt><dd>{formatDate(job.finishedAt)}</dd></div>
      </dl>
      {job.error&&<div className="form-error"><strong>Last error</strong><p>{job.error}</p></div>}
      <h3>Payload</h3><pre>{pretty(job.payload)}</pre>
      {job.result!==undefined&&job.result!==null&&<><h3>Result</h3><pre className="result">{pretty(job.result)}</pre></>}
      <h3>Execution history <span className="muted count">({logs.length})</span></h3>
      <div className="timeline">{logs.length===0?<p className="muted">No log entries yet.</p>:logs.map(l=><div className="timeline-entry" key={l.id}><span className={'log-dot '+l.level.toLowerCase()}/><div><small className="muted">{formatDate(l.createdAt)} · {l.level}</small><p>{l.message}</p></div></div>)}</div>
    </>}
  </Dialog>;
}

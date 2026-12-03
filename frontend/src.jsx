import React,{useEffect,useRef,useState} from 'react';
import {createRoot} from 'react-dom/client';
import './style.css';

const money = cents => new Intl.NumberFormat('en-IN',{style:'currency',currency:'INR'}).format(cents/100);
function amount(value) {
  if (!/^\d+(\.\d{1,2})?$/.test(value)) throw Error('Enter a positive amount with at most two decimal places.');
  const [whole, fraction=''] = value.split('.');
  return Number(whole)*100+Number(fraction.padEnd(2,'0'));
}
function Desk(){
  const [data,setData]=useState({budgets:[],requests:[],history:[]});
  const [actor,setActor]=useState('Asha'),[tab,setTab]=useState('Requests'),[status,setStatus]=useState('ALL');
  const [selected,setSelected]=useState(''),[feedback,setFeedback]=useState(''),[busy,setBusy]=useState(false);
  const lock=useRef(false),retry=useRef(new Map());
  async function load(){
    const result=await fetch('/api/state');
    if(!result.ok) throw Error('Could not load workspace');
    setData(await result.json());
  }
  useEffect(()=>{load().catch(e=>setFeedback(e.message));},[]);
  async function submit(event,fields){
    event.preventDefault();
    if(lock.current)return;
    lock.current=true;setBusy(true);setFeedback('');
    const form=event.currentTarget;
    try{
      const body={...Object.fromEntries(new FormData(form)),...fields,actor:actor.trim()};
      if(body.amount)body.amount=String(amount(body.amount));
      const fingerprint=JSON.stringify(body);
      const token=retry.current.get(fingerprint)||crypto.randomUUID();
      retry.current.set(fingerprint,token);
      const result=await fetch('/api/commands',{method:'POST',headers:{'X-Client':'desk-ui'},body:new URLSearchParams({...body,token})});
      const payload=await result.json();
      if(!result.ok){if(result.status<500)retry.current.delete(fingerprint);throw Error(payload.error);}
      await load();retry.current.delete(fingerprint);form.reset();setSelected('');setFeedback('Saved.');
    }catch(e){setFeedback(e.message);}
    finally{lock.current=false;setBusy(false);}
  }
  const total=data.budgets.reduce((s,b)=>s+b.ceiling,0);
  const spent=data.budgets.reduce((s,b)=>s+b.spent,0);
  return <main><header><div><p className="eyebrow">FINANCE OPERATIONS</p><h1>Funding Desk</h1></div><label>Demo actor<input value={actor} maxLength={50} onChange={e=>setActor(e.target.value)}/></label></header>
    <div className="stats">{[['Allocated',money(total)],['Committed',money(spent)],['Available',money(total-spent)]].map(([label,v])=><section key={label}><small>{label}</small><strong>{v}</strong></section>)}</div>
    <nav>{['Requests','Budgets','Audit'].map(t=><button key={t} aria-pressed={tab===t} onClick={()=>setTab(t)}>{t}</button>)}<button onClick={()=>load().catch(e=>setFeedback(e.message))}>Refresh</button></nav>
    <p role="status">{feedback}</p>
    {tab==='Budgets'&&<><form onSubmit={e=>submit(e,{action:'budget'})}><h2>Allocate a budget</h2><label>Name<input name="name" required maxLength={80}/></label><label>Allocation (₹)<input name="amount" type="number" min=".01" step=".01" required/></label><button disabled={busy}>Create budget</button></form>
    {data.budgets.map(b=><article key={b.id}><h3>{b.name}</h3><progress value={b.spent} max={b.ceiling}/><p>{money(b.spent)} used of {money(b.ceiling)}</p></article>)}</>}
    {tab==='Requests'&&<>{data.budgets.length===0?<p>Create your first budget in the Budgets tab.</p>:<form onSubmit={e=>submit(e,{action:'submit'})}><h2>Request funds</h2><label>Purpose<input name="title" maxLength={160} required/></label><label>Budget<select name="budget">{data.budgets.map(b=><option value={b.id} key={b.id}>{b.name}</option>)}</select></label><label>Amount (₹)<input name="amount" type="number" min=".01" step=".01" required/></label><button disabled={busy}>Submit request</button></form>}
    <label>Filter by status<select value={status} onChange={e=>setStatus(e.target.value)}>{['ALL','PENDING','APPROVED','REJECTED','WITHDRAWN'].map(s=><option key={s}>{s}</option>)}</select></label>
    {data.requests.filter(r=>status==='ALL'||r.status===status).map(r=><article key={r.id}><small>{r.budgetName} · {r.status}</small><h3>{r.title}</h3><p>{money(r.amount)} · Requested by {r.requester}</p>{r.status==='PENDING'&&<button onClick={()=>setSelected(selected===r.id?'':r.id)}>Review request</button>}
    {selected===r.id&&<form onSubmit={e=>submit(e,{id:r.id,version:r.version})}><label>Decision<select name="action">{(actor.trim().toLowerCase()===r.requester.toLowerCase()?['withdraw']:['approve','reject']).map(a=><option key={a}>{a}</option>)}</select></label><label>Reason<input name="note" required maxLength={240}/></label><button disabled={busy}>Confirm</button></form>}</article>)}</>}
    {tab==='Audit'&&<><h2>Recent activity</h2>{data.history.length===0&&<p>No activity yet.</p>}{data.history.map(h=><article key={h.seq}><small>{h.at} UTC · #{h.seq}</small><h3>{h.actor} · {h.action}</h3><p>{h.note}</p><code>{h.entity}</code></article>)}</>}
  </main>;
}
createRoot(document.getElementById('root')).render(<Desk/>);

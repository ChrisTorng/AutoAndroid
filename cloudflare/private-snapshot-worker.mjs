const HOST = "autoandroid-snapshots.christorng.idv.tw";
const MAX = 5 * 1024 * 1024;
const TTL = 86400;
const headers = {"Content-Type":"application/json; charset=utf-8","Cache-Control":"no-store","X-Content-Type-Options":"nosniff","Referrer-Policy":"no-referrer"};
const json = (v,s=200) => new Response(JSON.stringify(v),{status:s,headers});
const validId = s => typeof s==="string" && /^[a-f0-9-]{36}$/.test(s);
const validSecret = s => typeof s==="string" && /^[a-f0-9]{64}$/.test(s);
const hex = a => Array.from(a,x=>x.toString(16).padStart(2,"0")).join("");
const sha = async s => hex(new Uint8Array(await crypto.subtle.digest("SHA-256",new TextEncoder().encode(s))));
async function read(req,limit){
  if(Number(req.headers.get("content-length")||0)>limit || !req.body) throw Error();
  const reader=req.body.getReader(); const chunks=[]; let total=0;
  try { while(true){const {done,value}=await reader.read();if(done)break;total+=value.byteLength;if(total>limit){await reader.cancel();throw Error();}chunks.push(value);} }
  finally{reader.releaseLock();}
  const all=new Uint8Array(total);let off=0;for(const c of chunks){all.set(c,off);off+=c.byteLength;}
  return JSON.parse(new TextDecoder("utf-8",{fatal:true}).decode(all));
}
async function authorized(env,d){
  if(!validId(d?.deviceId)||!validSecret(d?.secret))return false;
  const expected=await env.SNAPSHOTS.get("device:"+d.deviceId);
  if(!validSecret(expected))return false;
  const actual=await sha(d.secret);
  let diff=0;for(let i=0;i<64;i++)diff|=actual.charCodeAt(i)^expected.charCodeAt(i);
  return diff===0;
}
export default {async fetch(req,env){
  try {
    const u=new URL(req.url);
    if(u.hostname!==HOST || u.search) return json({error:"not found"},404);
    if(req.method==="GET" && u.pathname==="/health")return json({ok:true,service:"autoandroid-private-snapshots",retentionHours:24});
    if(req.method!=="POST" || !["/api/pair","/api/status","/api/upload","/api/delete"].includes(u.pathname))return json({error:"not found"},404);
    if(!req.headers.get("content-type")?.startsWith("application/json"))return json({error:"unsupported media type"},415);
    let d;try{d=await read(req,u.pathname==="/api/upload"?MAX:8192);}catch{return json({error:"invalid or oversized request"},400);}
    if(u.pathname==="/api/pair"){
      if(!validId(d?.deviceId)||!validSecret(d?.secret))return json({error:"invalid device"},400);
      const rateKey="rate:"+await sha((req.headers.get("CF-Connecting-IP")||"unknown")+":"+new Date().toISOString().slice(0,13));
      const n=Number(await env.SNAPSHOTS.get(rateKey)||0);
      if(n>=5)return json({error:"rate limited"},429);
      await env.SNAPSHOTS.put(rateKey,String(n+1),{expirationTtl:3600});
      const code=hex(crypto.getRandomValues(new Uint8Array(10))).toUpperCase();
      await env.SNAPSHOTS.put("pending:"+code,JSON.stringify({deviceId:d.deviceId,digest:await sha(d.secret),requestedAt:new Date().toISOString()}),{expirationTtl:3600});
      return json({pairingCode:code,expiresMinutes:60});
    }
    const ok=await authorized(env,d);
    if(u.pathname==="/api/status")return json({authorized:ok});
    if(!ok)return json({error:"device not paired"},403);
    if(u.pathname==="/api/delete"){
      if(!validId(d.snapshotId))return json({error:"invalid id"},400);
      const key="snapshot:"+d.snapshotId;
      const stored=await env.SNAPSHOTS.getWithMetadata(key);
      if(!stored.value||stored.metadata?.deviceId!==d.deviceId)return json({error:"not found"},404);
      await env.SNAPSHOTS.delete(key);return json({ok:true});
    }
    if(!d.snapshot||d.snapshot.format!=="AutoAndroid.PrivateSnapshot/1"||!Array.isArray(d.snapshot.nodes)||d.snapshot.nodes.length>5000)return json({error:"invalid snapshot"},400);
    const id=crypto.randomUUID();
    const receivedAt=new Date().toISOString();
    await env.SNAPSHOTS.put("snapshot:"+id,JSON.stringify({snapshotId:id,receivedAt,snapshot:d.snapshot}),{expirationTtl:TTL,metadata:{deviceId:d.deviceId,receivedAt}});
    return json({ok:true,snapshotId:id,retentionHours:24});
  }catch{return json({error:"service unavailable"},503);}
}};

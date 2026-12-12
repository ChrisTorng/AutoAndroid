import test from "node:test";
import assert from "node:assert/strict";
import worker from "./private-snapshot-worker.mjs";
import { webcrypto } from "node:crypto";
globalThis.crypto ??= webcrypto;
const data = new Map();
const env = { SNAPSHOTS: {
  async get(k){return data.get(k)?.value ?? null;},
  async put(k,value,opts){data.set(k,{value,metadata:opts?.metadata,expirationTtl:opts?.expirationTtl});},
  async getWithMetadata(k){return data.get(k) ?? {value:null,metadata:null};},
  async delete(k){data.delete(k);}
}};
const host="https://autoandroid-snapshots.christorng.idv.tw";
async function request(path,body,origin=host){
  return worker.fetch(new Request(origin+path,body===undefined?{}:{method:"POST",headers:{"content-type":"application/json"},body:JSON.stringify(body)}),env);
}
test("approval is required, upload private, bounded retention, device-scoped deletion",async()=>{
  const a={deviceId:"01234567-0123-4123-8123-0123456789ab",secret:"a".repeat(64)};
  const b={deviceId:"11234567-0123-4123-8123-0123456789ab",secret:"b".repeat(64)};
  const snapshot={format:"AutoAndroid.PrivateSnapshot/1",nodes:[{attr:{text:"synthetic"}}]};
  assert.equal((await request("/health")).status,200);
  assert.equal((await request("/health",undefined,"https://example.com")).status,404);
  assert.equal((await request("/api/upload",{...a,snapshot})).status,403);
  const pair=await request("/api/pair",a);
  assert.equal(pair.status,200);
  const code=(await pair.json()).pairingCode;
  const pending=JSON.parse(data.get("pending:"+code).value);
  assert.equal(pending.deviceId,a.deviceId);
  assert.notEqual(pending.digest,a.secret);
  assert.equal((await (await request("/api/status",a)).json()).authorized,false);
  await env.SNAPSHOTS.put("device:"+a.deviceId,pending.digest);
  await env.SNAPSHOTS.delete("pending:"+code);
  assert.equal((await (await request("/api/status",a)).json()).authorized,true);
  const upload=await request("/api/upload",{...a,snapshot});
  assert.equal(upload.status,200);
  assert.equal(upload.headers.get("cache-control"),"no-store");
  const id=(await upload.json()).snapshotId;
  assert.equal(data.get("snapshot:"+id).expirationTtl,86400);
  assert.equal((await request("/api/read",{...a,snapshotId:id})).status,404);
  assert.equal((await request("/snapshot/"+id)).status,404);
  const p2=await (await request("/api/pair",b)).json();
  const bDigest=JSON.parse(data.get("pending:"+p2.pairingCode).value).digest;
  await env.SNAPSHOTS.put("device:"+b.deviceId,bDigest);
  assert.equal((await request("/api/delete",{...b,snapshotId:id})).status,404);
  assert.equal((await request("/api/upload",{...a,snapshot:{format:"bad",nodes:[]}})).status,400);
  assert.equal((await request("/api/upload",{...a,snapshot:{...snapshot,padding:"x".repeat(5*1024*1024)}})).status,400);
  assert.equal((await request("/api/delete",{...a,snapshotId:id})).status,200);
  assert.equal(data.has("snapshot:"+id),false);
  await env.SNAPSHOTS.delete("device:"+a.deviceId);
  assert.equal((await request("/api/upload",{...a,snapshot})).status,403);
});

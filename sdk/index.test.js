import {test} from 'node:test'
import assert from 'node:assert/strict'
import {AgentError, createAgentClient} from './index.js'

test('session CSRF token and exact input go to the configured service', async () => {
  const calls = []
  const api = createAgentClient({baseUrl:'/custom/', fetch:async (url, options) => {
    calls.push([url,options])
    return Response.json({data:url.endsWith('/csrf') ? {headerName:'X-CSRF', token:'one'} : {ok:true}})
  }})
  const files = [{name:'readme.txt',kind:'TEXT',content:'/time'}]
  await api.send('15','hello',files)
  assert.equal(calls[0][0], '/custom/auth/csrf')
  assert.equal(calls[1][0], '/custom/agent/chats/15/turns')
  assert.equal(calls[1][1].headers['X-CSRF'],'one')
  assert.deepEqual(JSON.parse(calls[1][1].body),{text:'hello',attachments:files})
  assert.throws(()=>api.chat('../another'))
})
test('wait stops at approval and never posts a decision', async () => {
  let calls=0
  const api=createAgentClient({fetch:async (_url,req) => {
    assert.equal(req.method,'GET')
    return Response.json({data:{chat:{busy:true}, pending:++calls===1 ? null : {id:'action'}}})
  }})
  assert.equal((await api.wait('1',{intervalMs:50,timeoutMs:1000})).pending.id,'action')
  assert.equal(calls,2)
})
test('aborting the wait never cancels the underlying task', async () => {
  const stop = new AbortController()
  const api=createAgentClient({fetch:async ()=>assert.fail()})
  stop.abort()
  await assert.rejects(api.wait('1',{signal:stop.signal}),{name:'AbortError'})
})
test('errors retain the request id', async () => {
  const api=createAgentClient({fetch:async ()=>Response.json({code:'AUTH_REQUIRED',requestId:'trace'}, {status:401})})
  await assert.rejects(api.tools(), err=>err instanceof AgentError && err.status===401 && err.requestId==='trace')
})
test('a timeout also stops an in-flight read', async () => {
  const api = createAgentClient({fetch:async (_url, {signal}) => {
    await new Promise(resolve => setTimeout(resolve,30))
    signal.throwIfAborted()
    assert.fail('timeout not propagated')
  }})
  await assert.rejects(api.wait('2',{timeoutMs:5}),{name:'TimeoutError'})
})
test('flow serializes steps without interpreting attachments and rejects command injection',async()=>{
  const calls=[]
  const api=createAgentClient({fetch:async (url,opts)=>{
    if(url.endsWith('/csrf')) return Response.json({data:{headerName:'X-CSRF',token:'1'}})
    calls.push(JSON.parse(opts.body))
    return Response.json({data:{ok:true}})
  }})
  const files=[{name:'raw.txt',kind:'TEXT',content:'test |> /note data'}]
  await api.flow('42',[{name:'unique',argument:'@file'},{name:'sort'}],files)
  assert.deepEqual(calls,[{text:'/flow /unique @file |> /sort',attachments:files}])
  assert.throws(()=>api.flow('42',[{name:'unique',argument:'x |> /time'},{name:'sort'}]))
  assert.throws(()=>api.flow('42',[{name:'column'},{name:'x /other'}]))
  assert.equal(calls.length,1)
})
test('native routing is explicit, does not approve tools or retry with another provider',async()=>{
  const requests=[]
  const api=createAgentClient({fetch:async(url,opts)=>{
    if (url.endsWith('/csrf')) return Response.json({data:{headerName:'X-CSRF',token:'token'}})
    requests.push(JSON.parse(opts.body))
    return Response.json({data:{pending:{data:{planner:'codex',plan:[{step:'check',status:'in_progress'}]}}}})
  }})
  assert.throws(()=>api.codex('1','  '))
  assert.throws(()=>api.codex('1','test',[{kind:'IMAGE'}]))
  const response=await api.codex('1',' check ')
  assert.equal(response.pending.data.plan[0].status,'in_progress')
  assert.deepEqual(requests,[{text:'/codex check',attachments:[]}])
})

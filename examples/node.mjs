// Local demo only. In a host application use a separate authenticated fetch per user.
import {createAgentClient} from '../sdk/index.js'

const password = process.env.AGENT_DEMO_PASSWORD
if (!password) throw new Error('Load the local .env file first')
const authorization = 'Basic ' + Buffer.from('1:' + password).toString('base64')
let cookie = ''
const client = createAgentClient({
  baseUrl:'http://127.0.0.1:8180/api/v1',
  async fetch(url, init) {
    const response = await fetch(url, {...init, redirect:'error', headers:{...init.headers, authorization, cookie}})
    const session = response.headers.getSetCookie().find(value => value.startsWith('JSESSIONID='))
    if (session) cookie = session.split(';')[0]
    return response
  }
})

const tools = await client.tools()
console.log('可用工具', tools.map(t => '/' + t.name))
const chat = await client.createChat({title:'Node.js 接入示例', approval:'CHANGES', strength:'BALANCED'})
await client.send(chat.id, '/time')
const state = await client.wait(chat.id)
if (state.pending) console.log('等待用户确认', state.pending)
else console.log(state.messages.at(-1).text)

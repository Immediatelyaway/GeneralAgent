// Pass an authenticated, per-user client and an existing idle chat.
// Call explicitly after explaining which provider will receive the request.
export async function requestCodex(client, chatId, goal) {
  if (!(await client.session()).codexAvailable) throw new Error('本机未启用 Codex')
  await client.codex(chatId, goal)
  const state = await client.wait(chatId)
  if (state.pending) {
    // Render the entire pending item, then resolve only after the user responds.
    return {plan:state.pending.data?.plan ?? [], pending:state.pending}
  }
  return {answer:state.messages.at(-1)?.text}
}

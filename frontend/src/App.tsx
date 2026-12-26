import { useEffect, useRef, useState } from 'react'
import './App.css'

type Message = { text: string; time: string; mine?: boolean; photo?: boolean }
type Chat = { id: string; name: string; status: string; messages: Message[] }

// Локальные данные для первого урока. После перезагрузки демо начинается заново.
const initialChats: Chat[] = [
  { id: 'amina', name: 'Амина', status: 'в сети', messages: [
    { text: 'Помнишь наш двор?', time: '18:19' },
    { text: 'Ещё бы!', time: '18:21', mine: true },
    { text: 'Велосипед и качели во дворе', time: '18:22', photo: true },
    { text: 'Скинь ещё 😊', time: '18:24', mine: true },
  ] },
  { id: 'friends', name: 'Друзья', status: '5 участников', messages: [
    { text: 'Кто идёт на набережную?', time: '16:01', mine: true },
    { text: 'Встречаемся завтра?', time: '16:08' },
  ] },
  { id: 'timur', name: 'Тимур', status: 'был в сети в 14:37', messages: [
    { text: 'Нашёл старый альбом?', time: '14:30', mine: true },
    { text: 'Скинул фотки!', time: '14:37' },
  ] },
  { id: 'family', name: 'Семья', status: '4 участника', messages: [
    { text: 'Когда все собираемся?', time: '12:03', mine: true },
    { text: 'Ужин в воскресенье!', time: '12:11' },
  ] },
]

const icons = {
  search: 'M17 10a7 7 0 1 1-14 0 7 7 0 0 1 14 0m-2 5 6 6',
  back: 'M20 12H4m7-7-7 7 7 7',
  smile: 'M22 12a10 10 0 1 1-20 0 10 10 0 1 1 20 0M8 14q4 5 8 0M9 9h.1M15 9h.1',
  send: 'M2 10 22 2 14 22 10 14 2 10ZM10 14 22 2',
  info: 'M22 12a10 10 0 1 1-20 0 10 10 0 1 1 20 0M12 11v6M12 7h.1',
}
function Icon({ name }: { name: keyof typeof icons }) {
  return <svg viewBox="0 0 24 24" aria-hidden="true"><path d={icons[name]} /></svg>
}

export default function App() {
  const [chats, setChats] = useState(initialChats)
  const [selected, setSelected] = useState('amina')
  const [mobileOpen, setMobileOpen] = useState(false)
  const [query, setQuery] = useState('')
  const [drafts, setDrafts] = useState<Record<string, string>>({})
  const [emoji, setEmoji] = useState(false)
  const [info, setInfo] = useState(false)
  const history = useRef<HTMLDivElement>(null)
  const input = useRef<HTMLInputElement>(null)
  const chat = chats.find(item => item.id === selected)!
  const draft = drafts[selected] ?? ''
  const visible = chats.filter(item => item.name.toLowerCase().includes(query.trim().toLowerCase()))

  useEffect(() => {
    const box = history.current
    if (box) box.scrollTop = box.scrollHeight
  }, [chat, mobileOpen, info])

  function changeDraft(text: string) {
    setDrafts(old => ({ ...old, [selected]: text }))
  }

  function send() {
    const text = draft.trim()
    if (!text) return
    const time = new Date().toLocaleTimeString('ru-RU', { hour: '2-digit', minute: '2-digit' })
    const updated = { ...chat, messages: [...chat.messages, { text, time, mine: true }] }
    setChats([updated, ...chats.filter(item => item.id !== selected)])
    changeDraft('')
    setEmoji(false)
    input.current?.focus()
  }

  return (
    <main className={mobileOpen ? 'app opened' : 'app'}>
      <header className="banner" aria-label="ZikZak — Веб-мессенджер. Лето ’74" />
      <div className="layout">
        <aside>
          <label className="search">
            <Icon name="search" />
            <input type="search" aria-label="Поиск чатов" placeholder="Поиск" value={query}
              onChange={e => setQuery(e.target.value)} />
          </label>
          <nav aria-label="Чаты">
            {visible.map(item => {
              const last = item.messages[item.messages.length - 1]
              return (
                <button key={item.id} className="contact" aria-pressed={selected === item.id}
                  onClick={() => {
                    setSelected(item.id)
                    setMobileOpen(true)
                    setEmoji(false)
                    setInfo(false)
                  }}>
                  <span className={'avatar ' + item.id} />
                  <strong>{item.name}</strong><time>{last.time}</time>
                  <span className="excerpt">{last.text}</span>
                </button>
              )
            })}
            {!visible.length && <p>Чаты не найдены</p>}
          </nav>
          <small>Демо · Сообщения хранятся до обновления страницы</small>
        </aside>

        <section aria-label={'Переписка · ' + chat.name}>
          <div className="top">
            <button className="back" aria-label="К чатам" onClick={() => setMobileOpen(false)}>
              <Icon name="back" />
            </button>
            <span className={'avatar ' + selected} />
            <div className="identity"><strong>{chat.name}</strong>
              <span>{chat.status === 'в сети' && <i />}{chat.status}</span>
            </div>
            <button aria-label="О чате" aria-expanded={info} onClick={() => setInfo(!info)}>
              <Icon name="info" />
            </button>
          </div>
          {info && <p className="notice">Демо · {chat.messages.length} сообщ.
            {' '}Отправка только в этом окне, без подключения к серверу.</p>}
          <div className="history" ref={history} role="log" aria-label="Сообщения">
            {chat.messages.map((message, index) => (
              <div key={index} className={message.photo ? 'photoRow' : message.mine ? 'mine bubble' : 'bubble'}>
                {message.photo ? <span className="photo" role="img" aria-label={message.text} /> : message.text}
                <time>{message.time}</time>
              </div>
            ))}
          </div>
          <form onSubmit={e => { e.preventDefault(); send() }}>
            {emoji && <div className="emojis">
              {['😊', '❤️', '👍', '😂', '🌿', '🔥'].map(face =>
                <button type="button" key={face} onClick={() => {
                  changeDraft(draft + face)
                  setEmoji(false)
                  input.current?.focus()
                }}>{face}</button>)}
            </div>}
            <input ref={input} value={draft} aria-label="Сообщение" placeholder="Сообщение"
              onChange={e => changeDraft(e.target.value)} />
            <button type="button" aria-label="Смайлики" aria-expanded={emoji} onClick={() => setEmoji(!emoji)}>
              <Icon name="smile" />
            </button>
            <button className="send" disabled={!draft.trim()} aria-label="Отправить">
              <Icon name="send" />
            </button>
          </form>
        </section>
      </div>
    </main>
  )
}

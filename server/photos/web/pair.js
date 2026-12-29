const clientId = '215083322620-5q0c7a16kklu73pjl5ap6bgetb229hph.apps.googleusercontent.com'
const scope = 'https://www.googleapis.com/auth/photospicker.mediaitems.readonly'
const sessions = 'https://photospicker.googleapis.com/v1/sessions'
const strings = {
  en: ['Choose photos for your TV', 'Only connect to your own TV. Confirm that the code on its screen matches this one.',
    'Choose your Google account. In Google Photos, search by album name, select one or more photos or videos and tap Done. Your TV gets temporary access to the selection. Close Google Photos on the TV to disconnect.',
    'Codes match · Sign in with Google', 'Scan a new QR code in Twinbox on your TV.', 'Connecting…',
    'Open this link in your browser, allow pop-ups and try again.', 'Google Photos did not grant access. Check your test account and try again.',
    'Google Photos is temporarily unavailable. Please try again.', 'Select photos and videos on your phone.'],
  ru: ['Выбор фото для телевизора', 'Подключайте только свой телевизор. Сверьте этот код с кодом на экране ТВ.',
    'Выберите свой аккаунт Google. В Google Фото найдите альбом по названию, отметьте один или несколько файлов и нажмите «Готово». Телевизор получит временный доступ к выбранным файлам. Чтобы отключиться, выйдите из Google Фото на ТВ.',
    'Код совпадает · Войти через Google', 'Отсканируйте новый QR-код в Twinbox на телевизоре.', 'Подключение…',
    'Откройте ссылку в браузере, разрешите всплывающие окна и повторите попытку.', 'Google Фото не предоставил доступ. Проверьте аккаунт тестировщика и повторите попытку.',
    'Google Фото временно недоступен. Попробуйте ещё раз.', 'Выберите фотографии и видео на телефоне.'],
  zh: ['为电视选择照片', '仅连接自己的电视。请确认电视屏幕上显示的代码与此处一致。',
    '选择您的 Google 账号。在 Google 相册中搜索相册名称，勾选一项或多项照片和视频，然后点按“完成”。电视将临时获得所选文件的访问权限。在电视上退出 Google 相册即可断开连接。',
    '代码一致 · 使用 Google 登录', '请在电视上的 Twinbox 中扫描新的二维码。', '正在连接…',
    '请在浏览器中打开链接，允许弹出窗口，然后重试。', 'Google 相册未授权。请检查测试账号后重试。', 'Google 相册暂时不可用，请重试。', '请在手机上选择照片和视频。']
}
const lang = navigator.language.slice(0,2)
const t = Object.prototype.hasOwnProperty.call(strings, lang) ? strings[lang] : strings.en
const el = s => document.querySelector(s)
const button = el('button'), status = el('[role=status]')
document.documentElement.lang = t === strings.zh ? 'zh-Hans' : t === strings.ru ? 'ru' : 'en'
document.title = 'Twinbox · ' + t[0]
el('h1').textContent = t[0]
const parts = /^#([A-Za-z0-9_-]{32})\.([A-Za-z0-9_-]{43})$/.exec(location.hash)
history.replaceState(null, '', location.pathname)
const decode = s => Uint8Array.from(atob(s.replaceAll('-', '+').replaceAll('_', '/')), c => c.charCodeAt(0))
const showError = i => {
  status.textContent = t[i]
  button.disabled = i === 4
  if (i === 4) button.hidden = true
}
async function connect() {
  const id = parts[1]
  const headers = {Authorization: 'Bearer ' + id}
  const check = await fetch('send', {headers, credentials:'omit', redirect:'error'})
  if (!check.ok) return showError(4)
  const key = await crypto.subtle.importKey('raw', decode(parts[2]), 'AES-GCM', false, ['encrypt'])
  const code = decode(id).slice(0,2).reduce((n,v) => n*256+v,0)
  el('strong').textContent = String(code).padStart(5,'0')
  el('strong').hidden = false
  el('#hint').textContent = t[1]
  el('#privacy').textContent = t[2]
  const script = document.createElement('script')
  script.src = 'https://accounts.google.com/gsi/client'
  await new Promise((resolve,reject) => {
    script.onload = resolve
    script.onerror = reject
    document.head.append(script)
  })
  const client = google.accounts.oauth2.initTokenClient({
    client_id:clientId, scope, include_granted_scopes:false, prompt:'select_account',
    error_callback: () => showError(6),
    callback: async result => {
      if (result.error || !result.access_token || !result.scope?.split(' ').includes(scope)) return showError(7)
      const authorization = {Authorization:'Bearer '+result.access_token}
      let session
      try {
        const res = await fetch(sessions, {method:'POST',headers:{...authorization,'Content-Type':'application/json'},
          body:'{}',redirect:'error',credentials:'omit'})
        if (!res.ok) return showError(res.status === 401 || res.status === 403 ? 7 : 8)
        session = await res.json()
        const target = new URL(session.pickerUri)
        if (!session.id || target.protocol !== 'https:' || !target.hostname.endsWith('.google.com')) throw Error()
        const data = new TextEncoder().encode(JSON.stringify({
          access:result.access_token, seconds:Number(result.expires_in), id:session.id,
          pollingConfig:session.pollingConfig, expireTime:session.expireTime
        }))
        const iv = crypto.getRandomValues(new Uint8Array(12))
        const body = await crypto.subtle.encrypt({name:'AES-GCM',iv,additionalData:new TextEncoder().encode(id)}, key, data)
        data.fill(0)
        const sent = await fetch('send',{method:'POST',headers,body:new Blob([iv,body]),credentials:'omit',redirect:'error'})
        if (!sent.ok) throw Error('expired')
        status.textContent=t[9]
        button.hidden=true
        location.replace(target.href)
      } catch (err) {
        if (session?.id) fetch(sessions+'/'+encodeURIComponent(session.id),{method:'DELETE',headers:authorization,redirect:'error'}).catch(()=>{})
        showError(err.message === 'expired' ? 4 : 8)
      }
    }
  })
  button.textContent=t[3]
  button.hidden=button.disabled=false
  button.onclick=()=>{
    button.disabled=true
    status.textContent=t[5]
    try { client.requestAccessToken() } catch { showError(6) }
  }
}
if (parts && crypto.subtle) connect().catch(()=>showError(8))
else showError(4)

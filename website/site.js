// Both languages, the downloads and the screenshots remain available without JavaScript.
const menu = document.querySelector('#menu')
const header = document.querySelector('header')
menu.hidden = false
function toggle(open) {
  header.classList.toggle('open', open)
  menu.setAttribute('aria-expanded', String(open))
}
menu.addEventListener('click', () => toggle(!header.classList.contains('open')))
document.addEventListener('click', e => { if (!menu.contains(e.target)) toggle(false) })
document.addEventListener('keydown', e => {
  if (e.key === 'Escape' && header.classList.contains('open')) {
    toggle(false)
    menu.focus()
  }
})
header.addEventListener('focusout', e => { if (!header.contains(e.relatedTarget)) toggle(false) })

const tabs = [...document.querySelectorAll('.tabs a')]
const gallery = document.querySelector('.gallery')
const shots = tabs.map(tab => document.querySelector(tab.hash))
gallery.classList.add('ready')
gallery.querySelector('.tabs').setAttribute('role','tablist')
function select(index) {
  tabs.forEach((tab,i) => {
    tab.setAttribute('aria-selected',String(i === index))
    tab.tabIndex = i === index ? 0 : -1
    shots[i].hidden = i !== index
  })
}
tabs.forEach((tab,index) => {
  tab.setAttribute('role','tab')
  tab.setAttribute('aria-controls',shots[index].id)
  shots[index].setAttribute('role','tabpanel')
  shots[index].tabIndex = 0
  tab.addEventListener('click', e => {
    e.preventDefault()
    select(index)
  })
  tab.addEventListener('keydown', e => {
    const next = {ArrowRight:(index+1)%tabs.length, ArrowLeft:(index+tabs.length-1)%tabs.length,
      Home:0, End:tabs.length-1}[e.key]
    if (next !== undefined) {
      e.preventDefault()
      select(next)
      tabs[next].focus()
    }
  })
})
const initial = tabs.findIndex(tab => tab.hash === location.hash)
select(initial < 0 ? (matchMedia('(max-width: 600px)').matches ? 1 : 0) : initial)
document.querySelectorAll('.lang,footer [lang]').forEach(link => {
  link.addEventListener('click', () => {
    if (['#downloads','#preview','#faq'].includes(location.hash)) link.hash = location.hash
  })
})

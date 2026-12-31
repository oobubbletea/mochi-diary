const roll = document.querySelector('.roll')
const arrows = document.querySelector('.arrows')
const [back, forward] = arrows.querySelectorAll('button')
const reduced = matchMedia('(prefers-reduced-motion: reduce)')
function updateArrows() {
  back.disabled = roll.scrollLeft < 2
  forward.disabled = roll.scrollWidth - roll.clientWidth - roll.scrollLeft < 2
}
function flip(direction) {
  const step = roll.children[1].offsetLeft - roll.children[0].offsetLeft
  const pageSize = Math.max(1, Math.floor(parseFloat(getComputedStyle(roll).getPropertyValue('--count'))))
  roll.scrollBy({left: direction * step * pageSize, behavior: reduced.matches ? 'instant' : 'smooth'})
}
arrows.hidden = false
back.onclick = () => flip(-1)
forward.onclick = () => flip(1)
roll.addEventListener('scroll', updateArrows, {passive:true})
window.addEventListener('resize', updateArrows)
updateArrows()

const scene = document.querySelector('.scene img')
const choices = document.querySelector('.moments')
choices.hidden = false
choices.addEventListener('click', event => {
  const selected = event.target.closest('button')
  if (!selected) return
  for (const btn of choices.children) btn.setAttribute('aria-pressed', String(btn === selected))
  scene.src = 'showcase/' + selected.dataset.gif + '.gif'
  scene.alt = '团子 · ' + selected.textContent
  document.querySelector('#line').textContent = selected.dataset.line
})

function openGuide() {
  if (location.hash === '#amap') document.querySelector('#amap').open = true
}
document.querySelector('.mapnote').addEventListener('click', () => { document.querySelector('#amap').open = true })
window.addEventListener('hashchange', openGuide)
openGuide()

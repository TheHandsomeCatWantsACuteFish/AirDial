import {readFileSync as read, writeFileSync as write, mkdirSync, cpSync, copyFileSync, existsSync} from 'node:fs'
import {Resvg} from '@resvg/resvg-js'
import {fileURLToPath} from 'node:url'
import {createHash} from 'node:crypto'

process.chdir(fileURLToPath(new URL('.', import.meta.url)))
const pkg = JSON.parse(read('package.json'))
const ver = pkg.version
const out = '../out/'
const work = '../build/clients/'
const ext = out + 'WanderDial-Chrome-Edge-' + ver
const win = out + 'WanderDial-Windows-x64-' + ver + '/ui'
const css = read('ui/index.html', 'utf8')
const pack = '../app/src/main/assets/stations.pack'
if (!read('ui/catalog.js', 'utf8').includes(createHash('sha256').update(read(pack)).digest('hex')))
  throw Error('Update bundled SHA-256 and revision in catalog.js')
if (JSON.parse(read('ui/manifest.json')).version !== ver) throw Error('Check version')
for (const dir of [ext, win, work]) mkdirSync(dir, {recursive: true})
const logo = read('logo.svg')
for (const size of [16,32,48,128,256]) {
  const png = new Resvg(logo, {fitTo: {mode:'width', value:size}}).render().asPng()
  if (size === 256) {
    const ico = Buffer.alloc(22)
    ico[2] = ico[4] = ico[10] = 1
    ico[12] = 32
    ico.writeUInt32LE(png.length, 14)
    ico[18] = 22
    write(work + 'icon.ico', Buffer.concat([ico,png]))
  } else {
    for (const dir of [ext,win]) write(dir + '/' + size + '.png',png)
  }
}
for (const dir of [ext, win]) {
  const copy = (from, to) => copyFileSync(from, dir + '/' + to)
  copy(pack, 'stations.pack')
  for (const file of ['style.css','language.js','player.js','catalog.js','app.js']) copy('ui/' + file, file)
  if (dir === ext) {
    cpSync('ui/_locales',dir + '/_locales',{recursive:true})
    for (const file of ['manifest.json','worker.js','audio.html','popup.html','popup.js']) copy('ui/' + file, file)
  }
  write(dir + '/index.html', dir === ext ? css.replace('<!--audio-->','') :
    css.replace('<!--audio-->','<script src="hls.min.js"></script><script src="player.js"></script>'))
  for (const [name, files] of Object.entries({'hls.js':['dist/hls.min.js'], 'js-sha256':['build/sha256.min.js'],
    'sql.js':['dist/sql-wasm.js','dist/sql-wasm.wasm']})) {
    const path = 'node_modules/' + name + '/'
    for (const file of files) copy(path + file, file.split('/').pop())
    copy(path + (existsSync(path + 'LICENSE') ? 'LICENSE' : 'LICENSE.txt'), name + '-LICENSE.txt')
  }
}

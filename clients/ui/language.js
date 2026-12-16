// Source strings are the Chinese UI. Only static controls and explicit labels are translated.
const english = Object.freeze({
  "波间 · AirDial": "AirDial",
  "波间": "AirDial",
  "发现电台": "Discover",
  "我的收藏": "Favorites",
  "最近收听": "Recent",
  "自建电台": "Custom",
  "添加电台": "Add station",
  "设置与更新": "Settings",
  "打开大窗口": "Open full player",
  "加载中…": "Loading…",
  "搜索电台、地区或类型": "Search stations",
  "搜索电台": "Search stations",
  "播放器": "Player",
  "准备收听": "Ready",
  "正在加载电台目录": "Loading station catalog",
  "上一个电台": "Previous station",
  "播放": "Play",
  "停止": "Stop",
  "下一个电台": "Next station",
  "随机收听": "Shuffle",
  "收藏": "Favorite",
  "选择线路": "Select stream",
  "线路": "Stream",
  "睡眠定时": "Sleep timer",
  "静音": "Mute",
  "取消静音": "Unmute",
  "音量": "Volume",
  "地区": "Region",
  "全球": "Worldwide",
  "中国地区": "Region in China",
  "电台列表": "Station list",
  "关闭": "Close",
  "电台列表更新": "Station updates",
  "每天自动检查一次": "Check automatically once a day",
  "立即检查": "Check now",
  "直播直连电台，目录从 GitHub 更新。收藏和收听记录保存在本机。": "Streams connect directly to broadcasters. The catalog comes from GitHub. Favorites and history stay on this device.",
  "电台名称": "Station name",
  "例如 我的音乐台": "e.g. My music station",
  "播放地址": "Stream URL",
  "也可导入 UTF-8 编码的 M3U 电台列表": "Or import a UTF-8 M3U playlist",
  "选择文件": "Choose file",
  "跟随系统": "System default",
  "界面语言 · Language": "Language · 界面语言",
  "正在连接": "Connecting",
  "正在直播": "Live",
  "连接失败，点击播放重试": "Failed to connect. Press play to retry.",
  "播放器连接失败，请重新打开波间": "Reopen AirDial to reconnect to the player.",
  "列表中暂无电台": "No stations in this list",
  "切换收藏": "Toggle favorite",
  "选择线路或管理电台": "Choose a stream or manage this station",
  "没有找到电台，换个关键词或筛选条件试试": "No stations found. Try a different search or filter.",
  "正在加载目录…": "Loading catalog…",
  "点电台旁的爱心，即可添加收藏": "Tap the heart beside a station to save it here.",
  "收听过的电台会显示在这里": "Stations you listen to will appear here.",
  "点击「＋」添加自己的电台": "Tap + to add a station.",
  "从自建电台中移除": "Remove from custom stations",
  "请先播放电台": "Play a station first",
  "取消定时": "Turn off timer",
  "仅支持 HTTP 和 HTTPS 直播地址": "Only HTTP and HTTPS streams are supported.",
  "请检查名称和 HTTP(S) 直播地址": "Check the name and stream URL",
  "文件超过 1 MB": "File exceeds 1 MB",
  "HLS 直播请直接填写网址": "Enter the HLS stream URL directly",
  "每次最多导入 1,000 个电台": "Import up to 1,000 stations at a time",
  "没有找到可用地址": "No valid stream URLs found",
  "全部地区": "All regions",
  "尚未检查更新": "Not checked yet",
  "正在检查…": "Checking…",
  "已更新。": "Updated. ",
  "已是最新。": "Up to date. ",
  "更新失败，继续使用本机目录。": "Update failed. The local catalog is still available.",
  "目录加载失败": "Could not load catalog",
  "请完整解压安装包后重试。": "Extract the entire archive and try again.",
  "其他地区": "Other regions",
  "自建": "Custom",
  "文件过大": "File too large",
  "目录校验失败": "Catalog verification failed",
  "不支持此目录版本": "Unsupported catalog version",
  "电台数量不符": "Station count mismatch",
  "下载失败": "Download failed",
  "清单格式不正确": "Invalid manifest",
  "{n} 个电台": "{n} stations",
  "{n} 条线路": "{n} streams",
  "{n}分": "{n}m",
  "{n} 分钟后停止": "Stop after {n} min",
  "当前目录共 {n} 个电台": "{n} stations in this catalog",
  "上次检查于 {n}": "Last checked {n}",
  "全部": "All",
  "音乐": "Music",
  "新闻": "News",
  "交通": "Traffic",
  "谈话": "Talk",
  "爵士": "Jazz",
  "古典": "Classical",
  "体育": "Sports",
  "综合": "General",
  "自定义": "Custom",
  "音频": "Audio",
  "中央广播电视总台": "China Media Group",
  "北京": "Beijing",
  "上海": "Shanghai",
  "云南": "Yunnan",
  "内蒙古": "Inner Mongolia",
  "台湾": "Taiwan",
  "吉林": "Jilin",
  "四川": "Sichuan",
  "天津": "Tianjin",
  "宁夏": "Ningxia",
  "安徽": "Anhui",
  "山东": "Shandong",
  "山西": "Shanxi",
  "广东": "Guangdong",
  "广西": "Guangxi",
  "新疆": "Xinjiang",
  "江苏": "Jiangsu",
  "江西": "Jiangxi",
  "河北": "Hebei",
  "河南": "Henan",
  "浙江": "Zhejiang",
  "海南": "Hainan",
  "湖北": "Hubei",
  "湖南": "Hunan",
  "甘肃": "Gansu",
  "福建": "Fujian",
  "西藏": "Tibet",
  "贵州": "Guizhou",
  "辽宁": "Liaoning",
  "重庆": "Chongqing",
  "陕西": "Shaanxi",
  "青海": "Qinghai",
  "香港": "Hong Kong",
  "黑龙江": "Heilongjiang"
})
const pref = 'language'
let locale, englishUI
function systemLanguage() {
  const language = window.airDialSystem || window.chrome?.i18n?.getUILanguage?.() || navigator.language
  return /^zh(?:-|$)/i.test(language) ? 'zh' : 'en'
}
function tr(text, value) {
  const translated = englishUI && Object.hasOwn(english,text) ? english[text] : text
  if (value === undefined) return translated
  if (englishUI && text === '{n} 个电台' && value === 1) return '1 station'
  const label = typeof value === 'number' ? value.toLocaleString(locale) : value
  return translated.replace('{n}',label)
}

// Snapshot the supplied UI before the catalog or user data enters the DOM.
const staticLabels = []
const walker = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT)
while (walker.nextNode()) {
  const node = walker.currentNode
  const key = node.data.trim()
  if (Object.hasOwn(english,key)) {
    const original = node.data
    staticLabels.push(() => { node.data = original.replace(key,tr(key)) })
  }
}
for (const el of document.querySelectorAll('[title],[placeholder],[aria-label]')) {
  for (const attr of ['title','placeholder','aria-label']) {
    const key = el.getAttribute(attr)
    if (key && Object.hasOwn(english,key)) staticLabels.push(() => {
      el.setAttribute(attr,tr(key))
      if (attr === 'title' && el.matches('button')) el.setAttribute('aria-label',tr(key))
    })
  }
}
function localize() {
  const mode = localStorage.getItem(pref) || 'system'
  englishUI = (mode === 'system' ? systemLanguage() : mode) !== 'zh'
  locale = englishUI ? 'en' : 'zh-CN'
  document.documentElement.lang = locale
  document.title = tr('波间 · AirDial')
  document.getElementById('language').value = mode
  for (const update of staticLabels) update()
  if (window.chrome?.action) chrome.action.setTitle({title:document.title})
}
localize()

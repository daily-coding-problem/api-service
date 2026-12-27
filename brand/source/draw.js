// node draw.js <folder of the API's JSON answers>: writes brand/banner.png and brand/banner.gif.
const fs = require('fs'), path = require('path'), os = require('os');
const { execFileSync } = require('child_process');
const { pathToFileURL } = require('url');
const puppeteer = require('puppeteer');

const answers = process.argv[2];
const brand = path.join(__dirname, '..');
const font = f => pathToFileURL(path.join(path.dirname(require.resolve('geist/font/sans')), 'fonts', f)).href;
const read = name => JSON.parse(fs.readFileSync(path.join(answers, `${name}.json`)));

const esc = s => String(s).replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;');
const colored = value => esc(JSON.stringify(value, null, 2))
  .replace(/^(\s*)("(?:[^"\\]|\\.)*")(:)/gm, '$1<span class="k">$2</span>$3')
  .replace(/(: |^\s*)("(?:[^"\\]|\\.)*")(,?)$/gm, '$1<span class="s">$2</span>$3')
  .replace(/(: )(\d+)(,?)$/gm, '$1<span class="s">$2</span>$3');
// The title bar can say 200 because capture.sh stops on any other status
const items = [
  { label: 'One problem', caption: 'Looks a problem up by its name', url: 'problems/two-sum', body: read('one') },
  { label: 'Every problem', caption: 'Lists every stored problem', url: 'problems', body: read('all') },
  { label: 'A random one', caption: 'Picks any stored problem', url: 'problems/random', body: read('random') },
  { label: 'Study plans', caption: 'Lists the plans, or opens one by name', url: 'study-plans', body: read('plans') },
];

const css = `
@font-face{font-family:LibreFranklin;src:url(${pathToFileURL(path.join(__dirname, 'LibreFranklin.ttf')).href});font-weight:100 900}
@font-face{font-family:GeistMono;src:url(${font('geist-mono/GeistMono-Variable.woff2')});font-weight:100 900}
*{box-sizing:border-box;margin:0;padding:0}
body{width:1600px;height:800px;background:#FFCDB8;color:#17121F;font-family:LibreFranklin;overflow:hidden;position:relative;-webkit-font-smoothing:antialiased}
.box{position:absolute;inset:0;border:4px solid #17121F}
.left{position:absolute;left:56px;top:48px;width:392px;bottom:108px}
.org{display:flex;align-items:center;gap:20px;font-size:22px;font-weight:500}
.org img{width:58px;height:58px;display:block;margin:-7px}
.name{font-size:58px;font-weight:800;letter-spacing:-.035em;line-height:1.08;margin-top:22px}
.sub{font-size:26px;line-height:1.25;color:#17121F;margin-top:12px;text-wrap:balance}
.rule{height:4px;background:#17121F;margin:22px 0 18px}
.item{height:62px;display:flex;align-items:center;font-size:31px;font-weight:500;color:#17121F;padding-left:20px;margin-left:-4px}
.item.on{background:#5145DD;color:#fff;font-weight:700;box-shadow:inset 0 0 0 4px #17121F}
.win{position:absolute;left:484px;top:40px;width:1076px;height:644px;box-shadow:0 0 0 2px #17121F;overflow:hidden;border:2px solid #17121F;background:#fff}
.bar{height:60px;display:flex;align-items:center;padding:0 28px;font:500 23px GeistMono;border-bottom:2px solid #17121F;white-space:pre}
.bar b{color:#5145DD;font-weight:600}.bar .status{margin-left:auto;color:#17121F}
.body{position:absolute;left:0;right:0;top:60px;bottom:0;overflow:hidden}
.mono{padding:22px 24px;font:400 21.8px/35px GeistMono;white-space:pre-wrap;overflow-wrap:anywhere}
.k{color:#5145DD}.s{color:#A8471C}
.fade{position:absolute;left:0;right:0;bottom:0;height:70px;background:linear-gradient(#ffffff00,#fff)}
.entry{position:absolute;left:56px;bottom:48px;display:flex}
.entry i{width:46px;height:46px;margin:0 -4px 0 0;border:4px solid #17121F;background:#fff;font:800 29px/38px LibreFranklin;text-align:center}
.entry i:last-child{background:linear-gradient(#fff,#fff) 50% 78%/52% 4px no-repeat #5145DD}
.cap{position:absolute;left:484px;width:1076px;top:706px;text-align:center;font-size:31px;font-weight:500;letter-spacing:-.005em}
`;

// shown is the fraction of the answer's lines on screen, which is what makes the GIF move
const page = (i, shown) => {
  const item = items[i];
  const lines = colored(item.body).split('\n');
  return `<!doctype html><meta charset=utf8><style>${css}</style><div class="box"></div>
<div class="left"><div class="org"><img src="avatar.png">Daily Coding Problem</div><div class="name">API Service</div><div class="sub">Problems and study plans as JSON</div><div class="rule"></div>${items.map((x, j) => `<div class="item${j === i ? ' on' : ''}">${x.label}</div>`).join('')}</div><div class="entry"><i>A</i><i>P</i><i></i></div>
<div class="win"><div class="bar"><b>GET</b> /api/v1/${item.url}<span class="status">200</span></div><div class="body"><div class="mono">${lines.slice(0, Math.ceil(lines.length * shown)).join('\n')}</div><div class="fade"></div></div></div>
<div class="cap">${item.caption}</div>`;
};

(async () => {
  const work = fs.mkdtempSync(path.join(os.tmpdir(), 'banner-'));
  // Written beside avatar.png so its relative address resolves
  const html = path.join(__dirname, '.page.html');
  const browser = await puppeteer.launch({ args: ['--allow-file-access-from-files', '--hide-scrollbars'] });
  try {
    const tab = await browser.newPage();
    await tab.setViewport({ width: 1600, height: 800 });
    const shoot = async (i, shown, file) => {
      fs.writeFileSync(html, page(i, shown));
      await tab.goto(pathToFileURL(html).href, { waitUntil: 'load' });
      await tab.evaluate(() => document.fonts.ready);
      const overflow = await tab.evaluate(() => {
        const bottom = document.querySelector('.left').getBoundingClientRect().bottom;
        return [...document.querySelectorAll('.item')].some(e => e.getBoundingClientRect().bottom > bottom + 2)
          || document.querySelector('.cap').scrollHeight > 60
          || document.querySelector('.bar').scrollWidth > document.querySelector('.bar').clientWidth;
      });
      if (overflow) throw new Error(`text does not fit in the "${items[i].label}" state`);
      await tab.screenshot({ path: file });
    };

    await shoot(0, 1, path.join(brand, 'banner.png'));
    let list = '', frame = 0;
    for (let i = 0; i < items.length; i++) {
      for (const [shown, seconds] of [[0.12, 0.35], [0.4, 0.3], [0.7, 0.3], [1, 2.1]]) {
        const file = `${String(frame++).padStart(2, '0')}.png`;
        await shoot(i, shown, path.join(work, file));
        list += `file '${file}'\nduration ${seconds}\n`;
      }
    }
    // ffmpeg's concat list ignores the last duration unless the file is named again
    list += `file '${String(frame - 1).padStart(2, '0')}.png'\n`;
    fs.writeFileSync(path.join(work, 'list.txt'), list);
    execFileSync('ffmpeg', ['-loglevel', 'error', '-y', '-f', 'concat', '-i', path.join(work, 'list.txt'), '-vf',
      'fps=10,split[a][b];[a]palettegen=max_colors=96:stats_mode=diff[p];[b][p]paletteuse=dither=none:diff_mode=rectangle',
      '-loop', '0', path.join(brand, 'banner.gif')], { stdio: 'inherit' });
    console.log('drew brand/banner.png and brand/banner.gif');
  } finally {
    await browser.close();
    fs.rmSync(html, { force: true });
    fs.rmSync(work, { recursive: true, force: true });
  }
})();

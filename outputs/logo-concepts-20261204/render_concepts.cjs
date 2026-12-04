const fs = require('node:fs/promises');
const path = require('node:path');
const sharp = require('/Users/evan/.cache/codex-runtimes/codex-primary-runtime/dependencies/node/node_modules/sharp');

(async () => {
  const dir = __dirname;
  const files = (await fs.readdir(dir)).filter(f => f.endsWith('参考.svg'));
  for (const file of files) {
    await sharp(path.join(dir, file), {density: 144}).png().toFile(path.join(dir, file.replace('.svg','.png')));
  }
  const items = JSON.parse(await fs.readFile(path.join(dir, 'concepts.json'), 'utf8'));
  const cards = items.map(c => `<button class="option" data-choice="${c.id}" aria-pressed="false"><img src="${c.id}-${c.name}-参考.png" alt="${c.id} ${c.name}，${c.tag}"><span>选择 ${c.id} · ${c.name}</span></button>`).join('');
  const html = `<!doctype html><html lang="zh-CN"><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1"><title>智颐云护 · 图标参考</title><style>*{box-sizing:border-box}body{margin:0;background:#f3f6f8;color:#101820;font-family:'PingFang SC',sans-serif}main{max-width:1440px;margin:auto;padding:40px 24px}header{display:flex;justify-content:space-between;align-items:end;gap:20px}h1{font-size:30px;margin:10px 0}p{color:#516574;line-height:1.7}.grid{display:grid;grid-template-columns:1fr 1fr;gap:22px;margin:32px 0}.option{display:block;border:2px solid transparent;border-radius:20px;background:white;overflow:hidden;padding:0;cursor:pointer;text-align:left;color:inherit}.option:hover{border-color:#84b9de}.option[aria-pressed=true]{border-color:#2466b3;box-shadow:0 0 0 4px #2466b31a}.option img{display:block;width:100%}.option span{display:block;font:600 18px 'PingFang SC',sans-serif;padding:0 25px 24px}a{color:#2466b3}#selected{padding:14px 20px;background:#e6f1f7;border-radius:12px;min-width:220px}@media(max-width:750px){.grid{grid-template-columns:1fr}header{display:block}main{padding:24px 14px}}</style><main><header><div><p>ZHIYI CARE / BRAND EXPLORATION</p><h1>智颐云护 · 四款图标参考</h1><p>点击标记你偏好的方案；选择只在当前页面显示。</p></div><div id="selected" aria-live="polite">尚未选择</div></header><div class="grid">${cards}</div><p><a href="智颐云护-四款图标参考.png" target="_blank" rel="noopener">打开完整对比图</a> · 所有方案均为概念参考，尚未替换应用图标。</p></main><script>document.querySelectorAll('.option').forEach(b=>b.addEventListener('click',()=>{document.querySelectorAll('.option').forEach(x=>x.setAttribute('aria-pressed','false'));b.setAttribute('aria-pressed','true');document.querySelector('#selected').textContent='当前偏好：'+b.querySelector('span').textContent.replace('选择 ','')}));</script></html>`;
  await fs.writeFile(path.join(dir, 'index.html'),html);
  console.log(JSON.stringify({rendered:files.length,folder:dir}));
})();

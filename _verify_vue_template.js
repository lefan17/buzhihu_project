// vue-template-compiler 模板校验：对本轮改动的 .vue 逐个解析 SFC 的 <template> 并编译
const fs = require('fs');
const path = require('path');
const { createRequire } = require('module');

const VUE_DIR = 'D:/DSH/DSH_project/buzhihu_project/buzhihu_project/vue';
const req = createRequire(path.join(VUE_DIR, 'package.json'));
const vtc = req('vue-template-compiler');

const files = [
  'src/components/PersonPage.vue',
  'src/views/Front.vue',
  'src/views/front/BlogDetail.vue',
  'src/views/manager/AdminPerson.vue',
  'src/views/manager/Report.vue',
  'src/views/manager/User.vue',
  'src/views/front/MyReports.vue',
];

let bad = 0;
console.log('vue-template-compiler version:', req('vue-template-compiler/package.json').version);
for (const rel of files) {
  const abs = path.join(VUE_DIR, rel);
  const src = fs.readFileSync(abs, 'utf8');
  const sfc = vtc.parseComponent(src);
  if (!sfc.template) {
    console.log(`[SKIP] ${rel} (no <template>)`);
    continue;
  }
  const res = vtc.compile(sfc.template.content);
  const errs = res.errors || [];
  const tips = res.tips || [];
  if (errs.length === 0) {
    console.log(`[OK]   ${rel}  template compiled, tips=${tips.length}`);
  } else {
    bad++;
    console.log(`[FAIL] ${rel}  errors=${errs.length}`);
    errs.forEach((e) => console.log('        ERR:', typeof e === 'string' ? e : JSON.stringify(e)));
  }
}
console.log(bad === 0 ? 'ALL_TEMPLATES_OK' : `TEMPLATE_ERRORS=${bad}`);
process.exit(bad === 0 ? 0 : 1);

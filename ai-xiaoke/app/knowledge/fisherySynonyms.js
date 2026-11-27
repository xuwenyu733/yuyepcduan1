/** 与 Java FisherySynonyms 对齐的轻量同义词（Skill 检索 / 本地语义用） */
const GROUPS = [
  ['烂鳃', '细菌性烂鳃', '鳃部发黑', '鳃丝腐烂', '烂鳃病', '烂腮', '鳃病'],
  ['溶氧', '溶解氧', '缺氧', '浮头', '泛塘'],
  ['氨氮', '非离子氨', '总氨', '氨氮超标'],
  ['厌食', '不开口', '不吃料', '不摄食', '吃料差', '摄食量下降', '摄食减弱', '不爱吃料', '吃料少'],
  ['鳃丝发黑', '鳃部发黑', '鳃丝腐烂', '花斑鳃'],
  ['水霉', '水霉病', '白毛', '水霉菌'],
  ['赤皮', '赤皮病', '出血性败血症'],
  ['肠炎', '肠炎病', '烂肠'],
  ['锚头蚤', '锚头鳋', '鱼虱'],
  ['投喂', '喂料', '投饵', '饲料投喂', '投饲'],
  ['水产养殖', '渔业养殖', '养鱼', '淡水养殖'],
  ['虾塘', '对虾池', '对虾养殖池', '养虾池', '虾池'],
  ['鱼病', '水产病害', '病害', '鱼病防治', '病害防治'],
  ['草鱼', '鯇鱼', '白鲩'],
  ['增氧', '增氧机', '曝气', '充氧'],
  ['换水', '加水', '排水', '注水'],
  ['水质', '水色', '水环境'],
  ['鱼池', '养殖池', '池塘', '网箱', '塘口'],
  ['苗种', '鱼苗', '种苗', '放苗'],
]

const INDEX = new Map()
for (const group of GROUPS) {
  const frozen = [...group]
  for (const word of frozen) INDEX.set(word.toLowerCase(), frozen)
}

export function expandQueryText(text, max = 24) {
  const raw = String(text || '').toLowerCase()
  const out = new Set()
  for (const [key, group] of INDEX.entries()) {
    if (raw.includes(key)) {
      for (const w of group) out.add(w)
      if (out.size >= max) break
    }
  }
  return [...out].slice(0, max)
}

export function expandTerms(terms, max = 28) {
  const out = new Set()
  for (const term of terms || []) {
    if (!term) continue
    out.add(term)
    const group = INDEX.get(String(term).toLowerCase())
    if (group) group.forEach((w) => out.add(w))
    const t = String(term)
    if (t.length >= 4) {
      for (const [key, group] of INDEX.entries()) {
        if (t.includes(key)) group.forEach((w) => out.add(w))
      }
    }
    if (out.size >= max) break
  }
  return [...out].slice(0, max)
}

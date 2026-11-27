/**
 * 离线对照：模拟 Java LIKE+语义RRF+标题去重（用本机 MySQL 知识库）。
 * 用法：node scripts/search-contrast.mjs
 */
import { execFileSync } from 'node:child_process'
import { expandQueryText, expandTerms } from '../app/knowledge/fisherySynonyms.js'
import { semanticOverlap } from '../app/knowledge/localSemantic.js'

function mysql(sql) {
  const out = execFileSync('mysql', ['-uroot', '-p123456', 'yudao1', '-N', '-e', sql], {
    encoding: 'utf8',
    stdio: ['ignore', 'pipe', 'pipe'],
  })
  return out
}

function loadKnowledge() {
  const raw = mysql(
    "SELECT id, IFNULL(node_title,''), IFNULL(LEFT(node_describe,4000),''), IFNULL(node_tag,'') FROM zk_konwledge_tree WHERE deleted=0 AND tenant_id=1",
  )
  return raw
    .trim()
    .split('\n')
    .filter(Boolean)
    .map((line) => {
      const [id, title, describe, tag] = line.split('\t')
      return {
        id: `knowledge-${id}`,
        title: title || '',
        content: describe || '',
        tags: tag || '',
        kind: 'knowledge',
        source: '知识库',
      }
    })
}

function wholeTerms(q) {
  const stop = new Set(['查询', '查看', '一下', '帮我', '请问', '什么', '怎么', '如何', '哪些', '相关', '资料', '数据', '记录', '怎么治'])
  let s = q
  for (const w of [...stop].sort((a, b) => b.length - a.length)) s = s.split(w).join(' ')
  const terms = []
  const re = /[\u4e00-\u9fff]+|[a-zA-Z0-9_-]{2,}/g
  let m
  while ((m = re.exec(s))) {
    const w = m[0].toLowerCase()
    if (!stop.has(w) && w.length >= 1) terms.push(w)
  }
  return terms
}

function lexicalScore(title, content, tags, primary, expanded) {
  const t = `${title}`.toLowerCase()
  const c = `${content}`.toLowerCase()
  const g = `${tags}`.toLowerCase()
  const primarySet = new Set(primary)
  let score = 0
  let primaryHits = 0
  const seen = new Set()
  for (const term of expanded) {
    if (!term || seen.has(term)) continue
    seen.add(term)
    const isPrimary = primarySet.has(term)
    let hit = false
    if (t.includes(term)) {
      score += isPrimary ? 6 : 3.5
      hit = true
    } else if (g.includes(term)) {
      score += isPrimary ? 4 : 2.5
      hit = true
    } else if (c.includes(term)) {
      score += isPrimary ? 2 : 1.2
      hit = true
    }
    if (hit && isPrimary) primaryHits++
  }
  if (primaryHits >= 2) score += primaryHits * 1.5
  return score
}

function rrfFuse(lists, topN = 8) {
  const byId = new Map()
  const rrf = new Map()
  lists.forEach((list, li) => {
    list.forEach((hit, i) => {
      const id = String(hit.id)
      if (!byId.has(id)) byId.set(id, hit)
      rrf.set(id, (rrf.get(id) || 0) + 1 / (60 + i + 1))
    })
  })
  return [...rrf.entries()]
    .sort((a, b) => b[1] - a[1])
    .slice(0, topN * 3)
    .map(([id, score]) => ({ ...byId.get(id), score: Math.round(score * 10000) / 10000 }))
}

function mergeByTitle(hits) {
  const map = new Map()
  for (const hit of hits) {
    const key = String(hit.title || '')
      .trim()
      .toLowerCase()
      .replace(/\s+/g, ' ')
    if (!map.has(key)) {
      map.set(key, { ...hit, ids: [hit.id], sources: [{ id: hit.id, source: hit.source }] })
    } else {
      const row = map.get(key)
      if (!row.ids.includes(hit.id)) {
        row.ids.push(hit.id)
        row.sources.push({ id: hit.id, source: hit.source })
      }
      if (String(hit.content || '').length > String(row.content || '').length) row.content = hit.content
      if ((hit.score || 0) > (row.score || 0)) row.score = hit.score
    }
  }
  return [...map.values()].sort((a, b) => (b.score || 0) - (a.score || 0)).slice(0, 8)
}

function search(corpus, q) {
  const primary = wholeTerms(q)
  const expanded = [...new Set([...expandTerms(primary, 28), ...expandQueryText(q, 16)])].filter((t) => t.length >= 2)
  const semQuery = `${q} ${expanded.join(' ')}`

  const lexicalLane = corpus
    .map((doc) => {
      const lex = lexicalScore(doc.title, doc.content, doc.tags, primary, expanded)
      return { ...doc, lexicalScore: lex, score: lex }
    })
    .filter((d) => d.lexicalScore > 0)
    .sort((a, b) => b.lexicalScore - a.lexicalScore)
    .slice(0, 80)

  const semanticLane = corpus
    .map((doc) => {
      const overlap = semanticOverlap(semQuery, `${doc.title} ${doc.tags}`)
      const lex = lexicalScore(doc.title, '', doc.tags, primary, expanded)
      const semLane = overlap * 10 + Math.min(lex, 12) * 0.25
      return { ...doc, semanticScore: overlap, score: semLane }
    })
    .filter((d) => d.score >= 0.35 || d.semanticScore >= 0.06)
    .sort((a, b) => b.score - a.score)
    .slice(0, 30)

  return {
    terms: primary,
    expanded,
    lexicalTop: lexicalLane.slice(0, 5).map((d) => d.title),
    semanticTop: semanticLane.slice(0, 5).map((d) => d.title),
    hits: mergeByTitle(rrfFuse([lexicalLane, semanticLane], 8)),
  }
}

const corpus = loadKnowledge()
const queries = ['厌食', '不开口', '鳃部发黑', '氨氮超标']
console.log(`knowledge=${corpus.length}`)
for (const q of queries) {
  const r = search(corpus, q)
  console.log('\n====', q, '====')
  console.log('terms:', r.terms.join('|'))
  console.log('expanded:', r.expanded.slice(0, 12).join('|'))
  console.log(
    'hits:',
    r.hits.map((h) => `${h.title.slice(0, 36)} (ids=${h.ids.length}, score=${h.score})`).join('\n      '),
  )
}

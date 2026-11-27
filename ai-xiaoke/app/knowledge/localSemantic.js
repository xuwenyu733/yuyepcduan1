/**
 * 轻量本地语义：字 bigram 余弦。无外部 Embedding 时作为向量侧车降级；
 * 配置 EMBEDDING_BASE_URL + EMBEDDING_API_KEY 时可换成真实向量（预留）。
 */

function bigrams(text) {
  const s = String(text || '').toLowerCase().replace(/\s+/g, '')
  const map = new Map()
  if (s.length < 2) {
    if (s) map.set(s, 1)
    return map
  }
  for (let i = 0; i < s.length - 1; i++) {
    const g = s.slice(i, i + 2)
    map.set(g, (map.get(g) || 0) + 1)
  }
  return map
}

export function semanticOverlap(a, b) {
  const q = bigrams(a)
  const d = bigrams(b)
  if (!q.size || !d.size) return 0
  let dot = 0
  let nq = 0
  let nd = 0
  for (const [k, v] of q) {
    nq += v * v
    if (d.has(k)) dot += v * d.get(k)
  }
  for (const v of d.values()) nd += v * v
  if (nq <= 0 || nd <= 0) return 0
  return dot / (Math.sqrt(nq) * Math.sqrt(nd))
}

/**
 * 对候选文档做语义补召回/重排，与词面结果按 id 去重融合。
 * lexicalHits: 已有库内结果；corpus: 可选更大候选池（如同租户最近录入）
 */
export function fuseLexicalAndSemantic(query, lexicalHits, corpus = [], topK = 8) {
  const byId = new Map()
  for (const hit of lexicalHits || []) {
    const id = String(hit.id)
    byId.set(id, {
      ...hit,
      lexicalScore: Number(hit.lexicalScore ?? hit.score ?? 1),
      semanticScore: Number(hit.semanticScore ?? semanticOverlap(query, `${hit.title || ''} ${hit.content || ''}`)),
    })
  }
  for (const doc of corpus || []) {
    const id = String(doc.id)
    const sem = semanticOverlap(query, `${doc.title || ''} ${doc.content || ''} ${doc.tags || ''}`)
    if (sem < 0.08) continue
    const prev = byId.get(id)
    if (!prev) {
      byId.set(id, {
        ...doc,
        lexicalScore: 0,
        semanticScore: sem,
        matchPath: 'semantic_sidecar',
      })
    } else if (sem > (prev.semanticScore || 0)) {
      prev.semanticScore = sem
      prev.matchPath = prev.lexicalScore > 0 ? 'lexical_plus_semantic' : 'semantic_sidecar'
    }
  }
  const fused = [...byId.values()].map((h) => {
    const lexical = Number(h.lexicalScore || 0)
    const semantic = Number(h.semanticScore || 0)
    const score = 0.45 * lexical + 0.55 * (semantic * 12)
    return { ...h, score: Math.round(score * 100) / 100, semanticScore: Math.round(semantic * 1000) / 1000 }
  })
  fused.sort((a, b) => b.score - a.score)
  return fused.slice(0, topK)
}

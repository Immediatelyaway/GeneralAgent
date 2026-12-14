import { getDocument, GlobalWorkerOptions } from 'pdfjs-dist/legacy/build/pdf.mjs'
import workerUrl from 'pdfjs-dist/legacy/build/pdf.worker.min.mjs?worker&url'

GlobalWorkerOptions.workerSrc=workerUrl
// Keep CJK character maps on the same host. The PDF cannot supply a fetch URL.
const maps=import.meta.glob<string>('/node_modules/pdfjs-dist/cmaps/*.bcmap',{query:'?url&no-inline',import:'default',eager:true})
class LocalMaps {
  async fetch({name}:{name:string}) {
    const url=maps['/node_modules/pdfjs-dist/cmaps/'+name+'.bcmap']
    if (!url) throw new Error('未知的 PDF 字符映射')
    const response=await fetch(url)
    if (!response.ok) throw new Error('无法载入 PDF 字符映射')
    return {cMapData:new Uint8Array(await response.arrayBuffer()),isCompressed:true}
  }
}

export function openAttachmentPdf(bytes:Uint8Array) {
  return getDocument({data:bytes,isEvalSupported:false,disableFontFace:true,
    useSystemFonts:true,useWorkerFetch:false,CMapReaderFactory:LocalMaps,maxImageSize:12_000_000,
    canvasMaxAreaInBytes:24_000_000,stopAtErrors:false,fontExtraProperties:true})
}

// Some East Asian fonts substitute radical glyphs without an NFKC mapping.
const equivalentRadicals:Record<string,string>={'⻅':'见','⻚':'页','⻛':'风','⻣':'骨','⻬':'齐'}
export function normalizePdfText(text:string) {
  return text.replace(/\u0001/g,' ').replace(/[\u0000\u0002-\u0008\u000B\u000C\u000E-\u001F]/g,'')
    .replace(/[\u2E80-\u2FDF\uF900-\uFAFF]/g,glyph=>equivalentRadicals[glyph]||glyph.normalize('NFKC'))
}

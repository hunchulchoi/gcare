/** Shared browser helpers for attachment download and file upload fields. */

export function parseContentDisposition(header) {
  if(typeof header!=='string'||!header)return 'download';
  const star=/filename\*\s*=\s*UTF-8''([^;]+)/i.exec(header);
  if(star){
    try{return basename(decodeURIComponent(star[1].trim().replace(/^"+|"+$/g,'')));}
    catch(_){ /* fall through */ }
  }
  const plain=/filename\s*=\s*("([^"]*)"|([^;]+))/i.exec(header);
  if(plain)return basename((plain[2]??plain[3]??'').trim());
  return 'download';
}

export function fileSelectedLabel(file) {
  if(!file)return '선택된 파일이 없습니다.';
  const size=Number.isFinite(file.size)?file.size.toLocaleString('ko-KR'):'0';
  return `${file.name||'file'} · ${size}bytes`;
}

export function appendFileField(file,fieldName='file',body=new FormData()) {
  body.append(fieldName,file);
  return body;
}

export function downloadBlob(doc,view,blob,filename) {
  const url=view.URL.createObjectURL(blob);
  try{
    const link=doc.createElement('a');
    link.href=url;
    link.download=basename(filename||'download');
    link.click();
  }finally{view.URL.revokeObjectURL(url);}
}

export async function downloadResponse(doc,view,response,fallbackName='download') {
  const name=parseContentDisposition(response.headers?.get?.('Content-Disposition'))||fallbackName;
  const blob=await response.blob();
  downloadBlob(doc,view,blob,name);
  return name;
}

function basename(value) {
  const text=String(value||'').trim();
  const parts=text.split(/[/\\]/);
  const name=parts[parts.length-1]||'download';
  return name.replace(/[\r\n]/g,'')||'download';
}

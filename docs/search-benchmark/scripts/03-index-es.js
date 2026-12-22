// 03. DB의 책을 Elasticsearch 인덱스 bk_<DB이름>으로 옮긴다. 앱의 settings.json/mappings.json과 동기화 배치의 초성 추출을 그대로 따른다.
// 사용법: node 03-index-es.js b14 b65 b330 b650
const fs=require('fs'),{spawn}=require('child_process'),rl=require('readline');
const path=require('path');const R=path.join(__dirname,'../../../boogle/app/src/main/resources/elasticsearch/');const st=JSON.parse(fs.readFileSync(R+'settings.json')),mp=JSON.parse(fs.readFileSync(R+'mappings.json'));
const CH=["ㄱ","ㄲ","ㄴ","ㄷ","ㄸ","ㄹ","ㅁ","ㅂ","ㅃ","ㅅ","ㅆ","ㅇ","ㅈ","ㅉ","ㅊ","ㅋ","ㅌ","ㅍ","ㅎ"];
// 상품명을 본제목·부제로 나눈다. 앱의 BookTitle.split과 같은 규칙: 따옴표·괄호 안의 " - "는 건너뛰고 마지막 " - "에서 나눈다
const BR={"『":"』","「":"」","《":"》","〈":"〉","“":"”","‘":"’"};
const split=s=>{const st=[];let cut=-1;for(let i=0;i<s.length;i++){const c=s[i];if(st.length&&c===st[st.length-1]){st.pop();continue}if(BR[c]){st.push(BR[c]);continue}
if((c==="'"||c==='"')&&(i===0||/\s/.test(s[i-1]))&&s.indexOf(c,i+1)>0){st.push(c);continue}if(!st.length&&s.startsWith(" - ",i))cut=i}
return cut<0?[s.trim(),null]:[s.slice(0,cut).trim(),s.slice(cut+3).trim()]};
const cho=s=>[...s].map(c=>{const k=c.codePointAt(0);return k>=0xAC00&&k<=0xD7A3?CH[Math.floor((k-0xAC00)/588)]:c}).join('');
const U='http://localhost:'+(process.env.ES_PORT||19300);const req=async(m,p,b,ct='application/json')=>{const r=await fetch(U+p,{method:m,headers:{'content-type':ct},body:b});const j=await r.json();if(!r.ok||j.errors)throw Error(JSON.stringify(j).slice(0,500));return j};
(async()=>{for(const d of process.argv.slice(2)){const ix='bk_'+d;const t0=Date.now();await fetch(U+'/'+ix,{method:'DELETE'});await req('PUT','/'+ix,JSON.stringify({settings:st,mappings:mp}));
const p=spawn('docker',['exec',process.env.PG||'bm-pg','psql','-U','bench','-d',d,'-qAtc',"copy (select replace(encode(convert_to(row_to_json(x)::text,'UTF8'),'base64'),E'\\n','') from (select b.book_id,title,author,publisher,description,price,published_date,b.category_id,product_type,standard_id,thumbnail_url,extract(epoch from updated_at)*1000 u,c.category_depth2 d2,c.mall_type from books b join categories c using(category_id) order by book_id) x) to stdout"]);
let buf=[],n=0;const fl=async()=>{if(buf.length){await req('POST','/'+ix+'/_bulk',buf.join('\n')+'\n','application/x-ndjson');buf=[]}};
for await(const l of rl.createInterface({input:p.stdout})){const b=JSON.parse(Buffer.from(l,'base64').toString('utf8'));
buf.push(JSON.stringify({index:{_id:String(b.book_id)}}),JSON.stringify({id:String(b.book_id),title:b.title,titleChosung:cho(b.title),mainTitle:split(b.title)[0],subtitle:split(b.title)[1],author:b.author,publisher:b.publisher,description:b.description,price:b.price,publishedDate:b.published_date,categoryId:b.category_id,productType:b.product_type,mallType:'BOOK',isbn:b.standard_id,thumbnailUrl:b.thumbnail_url,updatedAt:b.u==null?null:Math.round(b.u),categoryDepth2:b.d2}));n++;if(buf.length>=4000)await fl()}
await fl();await req('POST','/'+ix+'/_refresh');for(;;){const s=await req('GET','/'+ix+'/_stats/merge,segments');if(!s._all.total.merges.current)break;await new Promise(r=>setTimeout(r,2000))}
const c=(await req('GET','/'+ix+'/_count')).count;const s=(await req('GET','/'+ix+'/_stats/store,segments'))._all.total;console.log(d,'보낸',n,'색인',c,'크기MB',(s.store.size_in_bytes/1e6).toFixed(0),'세그먼트',s.segments.count,'초',((Date.now()-t0)/1000).toFixed(0))}})().catch(e=>{console.error(e);process.exit(1)})

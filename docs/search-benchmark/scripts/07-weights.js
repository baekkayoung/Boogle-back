// 07. 가중치 검증. 실제 도서만 있는 b14에서 검색어 30개를 앱 API로 검색하고, 측정 전에 정한 기준으로 맞는 결과를 센다.
// 사용법: app.sh start es b14 (가중치는 환경변수로 바꿈, 예: SEARCH_BOOST_SUBTITLEMATCH=5) → node 07-weights.js <이름>
// 결과: results/weights-<이름>.json. 두 결과 비교: node 07-weights.js --compare <기준 이름> <후보 이름>
const fs=require('fs'),path=require('path');const R=n=>path.join(__dirname,'../results/weights-'+n+'.json');
// 상품명을 본제목·부제로 나눈다 (03-index-es.js, 앱의 BookTitle.split과 같은 규칙)
const BR={"『":"』","「":"」","《":"》","〈":"〉","“":"”","‘":"’"};
const split=s=>{const st=[];let cut=-1;for(let i=0;i<s.length;i++){const c=s[i];if(st.length&&c===st[st.length-1]){st.pop();continue}if(BR[c]){st.push(BR[c]);continue}
if((c==="'"||c==='"')&&(i===0||/\s/.test(s[i-1]))&&s.indexOf(c,i+1)>0){st.push(c);continue}if(!st.length&&s.startsWith(" - ",i))cut=i}
return cut<0?[s.trim(),'']:[s.slice(0,cut).trim(),s.slice(cut+3).trim()]};
const JAVA=/자바(?! ?스크립트)|java(?!script)/i;
const ORIGINAL=/원서|영문판|paperback|hardcover|mass market|문고/i;
const byAuthor=name=>b=>name==='한강'?/(^|, )한강( \(|,|$)/.test(b.author):b.author.includes(name);
const first=(title,author)=>b=>b.main.startsWith(title)&&b.author.includes(author)&&!ORIGINAL.test(b.title);
// [종류, 검색어, 기준, 판정 방식] - count: 상위 10권 중 맞는 책 수, top1: 1위가 맞으면 1, topic: count + 본제목/부제 순서 위반 수
const Q=[
 ...['한강','히가시노 게이고','헤르만 헤세','유발 하라리','무라카미 하루키','조지 오웰'].map(k=>['저자',k,byAuthor(k),'count']),
 ['본제목','소년이 온다',first('소년이 온다','한강'),'top1'],['본제목','데미안',first('데미안','헤세'),'top1'],['본제목','채식주의자',first('채식주의자','한강'),'top1'],
 ['본제목','1984',first('1984','오웰'),'top1'],['본제목','사피엔스',first('사피엔스','하라리'),'top1'],['본제목','작별하지 않는다',first('작별하지 않는다','한강'),'top1'],
 ['저자+제목','한강 소년이 온다',first('소년이 온다','한강'),'top1'],['저자+제목','오웰 1984',first('1984','오웰'),'top1'],['저자+제목','헤세 데미안',first('데미안','헤세'),'top1'],
 ['저자+제목','히가시노 나미야',first('나미야 잡화점','히가시노'),'top1'],['저자+제목','하라리 사피엔스',first('사피엔스','하라리'),'top1'],
 ['주제','파이썬',/파이썬|python/i,'topic'],['주제','자바',JAVA,'topic'],['주제','경제',/경제/,'topic'],['주제','여행',/여행/,'topic'],['주제','리액트',/리액트|react/i,'topic'],['주제','스프링',/스프링|spring/i,'topic'],
 ...['한빛미디어','한빛 미디어','민음사'].map(k=>['출판사',k,b=>b.publisher.replace(/\s/g,'')===k.replace(/\s/g,''),'count']),
 ['표기 변형','쟈바',b=>JAVA.test(b.title),'count'],['표기 변형','파이선',b=>/파이썬|python/i.test(b.title),'count'],['표기 변형','리엑트',b=>/리액트|react/i.test(b.title),'count'],['표기 변형','ㅎㄹㅍㅌ',b=>/해리 ?포터/.test(b.title),'count']];
const strip=s=>(s||'').replace(/<[^>]*>/g,'');
async function run(name){const out=[];for(const[kind,k,crit,how]of Q){
 const r=await(await fetch('http://localhost:'+(process.env.APP_PORT||18090)+'/api/search?'+new URLSearchParams({keyword:k}))).json();
 const bs=r.page.content.map(x=>{const t=strip(x.title);const[main,sub]=split(t);return{title:t,main,sub,author:strip(x.author),publisher:strip(x.publisher),date:x.publishedDate,score:x.score}});
 const top=bs.slice(0,10);let hit,bad=0;
 if(how==='topic'){const inMain=b=>crit.test(b.main),inSub=b=>!crit.test(b.main)&&crit.test(b.sub);hit=top.filter(b=>crit.test(b.title)).length;
  // 받은 결과(최대 15권) 안에서 부제에만 그 말이 있는 책이 본제목에 있는 책보다 앞선 쌍의 수
  bs.forEach((b,i)=>{if(inSub(b))bad+=bs.slice(i+1).filter(inMain).length})}
 else if(how==='top1')hit=top[0]&&crit(top[0])?1:0;else hit=top.filter(crit).length;
const mark=b=>(how==='topic'?crit.test(b.title):crit(b))?'O':'X';
 out.push({kind,k,how,total:r.page.totalElements,hit,bad,top:top.map(b=>`${mark(b)} ${b.title.slice(0,50)} | ${b.author.slice(0,25)} | ${b.publisher} | ${b.date} | ${b.score?.toFixed(2)}`)});
 console.log(kind.padEnd(6),k.padEnd(12),'총',String(r.page.totalElements).padStart(4),'맞음',how==='top1'?(hit?'1위 O':'1위 X'):hit+'/'+top.length,how==='topic'?'순서 위반 '+bad:'')}
fs.writeFileSync(R(name),JSON.stringify(out,null,1));
const sum=out.reduce((a,x)=>(a.hit+=x.hit,a.bad+=x.bad,a),{hit:0,bad:0});console.log('합계 맞음',sum.hit,'순서 위반',sum.bad,'→',path.basename(R(name)))}
// 순서 비교는 점수를 빼고 책(제목·저자)만 본다. 가중치를 바꾸면 점수 값은 늘 달라진다
const books=x=>x.top.map(s=>s.split(" | ").slice(0,2).join(" | ")).join("\n");
function compare(a,b){const A=JSON.parse(fs.readFileSync(R(a))),B=JSON.parse(fs.readFileSync(R(b)));let worse=0,better=0,order=0;
 A.forEach((x,i)=>{const y=B[i];const d=y.hit-x.hit,e=x.bad-y.bad;const same=books(x)===books(y);if(d<0||e<0)worse++;else if(d>0||e>0)better++;if(!same)order++;
  if(d||e||!same)console.log(x.kind.padEnd(6),x.k.padEnd(12),'맞음',x.hit,'→',y.hit,'| 순서 위반',x.bad,'→',y.bad,same?'':'| 상위 10권 순서 바뀜')});
 console.log(`나빠짐 ${worse}, 좋아짐 ${better}, 순서만 바뀜 포함 달라진 검색어 ${order} / ${A.length}`)}
process.argv[2]==='--compare'?compare(process.argv[3],process.argv[4]):run(process.argv[2]);

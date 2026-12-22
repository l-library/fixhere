import fs from 'node:fs';
import { createRequire } from 'node:module';
import os from 'node:os';
import path from 'node:path';
import {fileURLToPath, pathToFileURL} from 'node:url';
import {execFileSync} from 'node:child_process';
const root=fileURLToPath(new URL('../../', import.meta.url)).replace(/\/$/, '');
if (!process.env.MARKED_MODULE) throw new Error('Set MARKED_MODULE to an already installed marked ES module.');
const {marked}=await import(pathToFileURL(path.resolve(process.env.MARKED_MODULE)).href);
const temporary=fs.mkdtempSync(path.join(os.tmpdir(), 'fixhere-report-'));
const require=createRequire(root+'/frontend/package.json');
const {chromium}=require('playwright');
const source=fs.readFileSync(root+'/docs/fixhere-report.md','utf8');
const pages=source.split('<!-- page -->');
const css=`
@page { size: A4; margin: 14mm 14mm 16mm; }
* { box-sizing: border-box; }
html, body { margin: 0; padding: 0; background: white; color: #202938; }
body { font-family: 'Liberation Sans', 'Noto Sans CJK SC', sans-serif; font-size: 9.8pt; line-height: 1.36; }
.page { width: 182mm; height: 264mm; display: flow-root; break-after: page; position: relative; }
.page:last-child { break-after: auto; }
h1 { font-size: 17pt; line-height: 1.18; margin: 0 0 12px; padding-bottom: 9px; border-bottom: 2px solid #244b77; color: #17395f; font-weight: 650; }
h2 { font-size: 12.4pt; line-height: 1.22; margin: 13px 0 8px; color: #17395f; }
h3 { font-size: 10.4pt; line-height: 1.25; margin: 13px 0 6px; color: #244b77; }
p { margin: 7px 0; }
ul, ol { margin: 6px 0 10px; padding-left: 21px; }
li { margin: 5px 0; }
a { color: #244b77; text-decoration: none; overflow-wrap: anywhere; }
strong { font-weight: 650; }
code { font-family: 'Liberation Mono', monospace; font-size: .87em; overflow-wrap: anywhere; }
pre { font-family: 'Liberation Mono', monospace; font-size: 8.4pt; line-height: 1.3; border: 1px solid #dce3eb; background: #f5f7fa; padding: 8px 10px; white-space: pre-wrap; overflow-wrap: anywhere; margin: 8px 0; }
pre code { font-size: inherit; }
table { width: 100%; border-collapse: collapse; margin: 9px 0; font-size: 9.1pt; line-height: 1.32; table-layout: auto; }
th { text-align: left; color: #183a60; background: #edf2f7; font-weight: 650; }
th, td { border-bottom: 1px solid #dce3eb; padding: 5px 7px; vertical-align: top; overflow-wrap: anywhere; }
tr { break-inside: avoid; }
figure { margin: 10px 0 12px; break-inside: avoid; }
figure img { display: block; max-width: 100%; width: 100%; height: auto; object-fit: contain; margin: 0 auto; }
figcaption { font-size: 8.2pt; color: #526074; line-height: 1.25; margin: 5px 0 0; }
.two-columns, .report-ai { display: grid; grid-template-columns: 1fr 1fr; gap: 12px; align-items: start; margin: 9px 0 12px; }
.two-columns figure, .report-ai figure { margin: 0; }
.report-ai { grid-template-columns: 1.5fr 1fr; }
.report-ai img { max-height: 113mm; width: auto; }
.browse-images img { max-height: 112mm; width: auto; }
.architecture-image { max-height: 153mm; width: auto; }
.data-image { max-height: 163mm; width: auto; }
.transaction-image { max-height: 172mm; width: auto; }
.openapi-image { max-height: 105mm; width: auto; }
.cover-title { font-size: 48pt; line-height: 1.1; color: #17395f; font-weight: 700; margin: 24px 0 4px; letter-spacing: -1.5px; }
.cover-subtitle { font-size: 15pt; color: #526074; margin-bottom: 19px; }
.page:nth-child(1) table { font-size: 9.8pt; }
.page:nth-child(2) table { font-size: 9.4pt; }
.page:nth-child(2) th, .page:nth-child(2) td { padding-top: 4px; padding-bottom: 4px; }
.page:nth-child(3) td:first-child, .page:nth-child(4) table:first-of-type td:first-child { width: 23%; }
.page:nth-child(8) figure:first-of-type img { max-height: 85mm; width: auto; }
.page:nth-child(9) figure { margin: 7px 0; }
.page:nth-child(9) figure img { max-height: 49mm; width: auto; }
.page:nth-child(9) .two-columns img { max-height: 32mm; }
.page:nth-child(9) table { font-size: 8.8pt; }
.page:nth-child(10) { font-size: 9.4pt; }
.page:nth-child(10) table { font-size: 8.8pt; }
.page:nth-child(14) h2 { margin-top: 0; }
`;
const html=`<!doctype html><html lang="en"><head><meta charset="utf-8"><title>FixHere project report</title><base href="file://${root}/docs/"><style>${css}</style></head><body>${pages.map((p,i)=>`<section class="page" data-page="${i+1}">${marked.parse(p)}</section>`).join('\n')}</body></html>`;
const htmlPath=path.join(temporary, 'report.html');
fs.writeFileSync(htmlPath,html);
const browser=await chromium.launch({headless:true});
const page=await browser.newPage({viewport:{width:1000,height:1200},deviceScaleFactor:1});
await page.goto(pathToFileURL(htmlPath).href);
// The PDF outline supplies navigation; local paths must not become file URLs.
await page.evaluate(()=>{for(const a of document.querySelectorAll('a[href]')){if(!/^[a-z][a-z0-9+.-]*:/i.test(a.getAttribute('href')))a.replaceWith(...a.childNodes);}});
await page.evaluate(()=>document.fonts.ready);
await page.emulateMedia({media:'print'});
const checks=await page.evaluate(()=>({images:[...document.images].map(i=>({source:i.getAttribute('src'),complete:i.complete,width:i.naturalWidth,height:i.naturalHeight})),pages:[...document.querySelectorAll('.page')].map(s=>{const r=s.getBoundingClientRect();const children=[...s.querySelectorAll('*')].map(c=>c.getBoundingClientRect());return {page:s.dataset.page,height:r.height,scrollHeight:s.scrollHeight,contentBottom:Math.max(...children.map(c=>c.bottom))-r.top,overflow:Math.max(...children.map(c=>c.bottom))-r.bottom,horizontalOverflow:Math.max(...children.map(c=>c.right))-r.right};})}));
fs.writeFileSync(path.join(temporary,'layout.json'),JSON.stringify(checks,null,2));
if(checks.images.some(i=>!i.width)){await browser.close();throw new Error('A report image failed to load.');}
if(checks.pages.some(p=>p.overflow>1 || p.horizontalOverflow>1)){await browser.close();throw new Error('Report content exceeds its page bounds.');}
console.log(JSON.stringify(checks.pages.filter(p=>p.overflow>1 || p.horizontalOverflow>1),null,2));
console.log('Images:',checks.images.length,'missing:',checks.images.filter(i=>!i.width).length);
await page.pdf({path:path.join(temporary,'report.pdf'),format:'A4',printBackground:true,preferCSSPageSize:true,displayHeaderFooter:true,headerTemplate:'<span></span>',footerTemplate:'<div style="font-family:Arial;font-size:8px;color:#637084;margin:0 14mm;width:100%;display:flex;justify-content:space-between"><span>FixHere · CST3492 Assignment B</span><span class="pageNumber"></span></div>',tagged:true,outline:true});
await browser.close();
const pdfPath=path.join(temporary,'report.pdf');
const info=execFileSync('pdfinfo',[pdfPath],{encoding:'utf8'});
const count=Number(info.match(/^Pages:\s+(\d+)/m)?.[1]);
if(count!==pages.length || count>25) throw new Error('PDF pagination differs from the source or exceeds 25 pages.');
const text=execFileSync('pdftotext',['-layout',pdfPath,'-'],{encoding:'utf8'}).split('\f');
for(let i=0;i<pages.length;i++){const heading=pages[i].match(/^#{1,2} (.+)$/m)?.[1];if(!heading || !text[i].replace(/\s+/g,' ').includes(heading))throw new Error('PDF heading mismatch on page '+(i+1));}
fs.copyFileSync(pdfPath,root+'/docs/fixhere-report.pdf');
console.log('PDF verified:',count,'pages. Rendering evidence:',temporary);

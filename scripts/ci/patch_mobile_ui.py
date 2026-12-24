#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""给上游运行体里的手机面板（ui/m/mobile.js）打「模型连通测试可选 API Key」补丁。

背景（上游 3.7.4 现状）：
  - 手机面板「在线模型连通测试」弹窗（函数 rk）没有 Key 选择器，调 /api/models/test 也不传 Key；
  - 全局请求函数 Op 会从本地缓存塞一个旧的 x-api-key（ou() 里的 p1()），一旦该 Key 被删/停用，
    后端就返回「所选 API Key 已失效、停用或不可用」，并且 Op 在 401 invalid_api_key 时会触发
    全局跳转到 Key 设置页，用户既没法在弹窗里换 Key，又被弹走。

补丁内容（只改前端静态 JS，不改二进制）：
  1. Op 新增 gatewayKey 选项：仅覆盖 x-api-key 请求头（保留面板会话的 Authorization / x-panel-token），
     且指定了 gatewayKey 时不再触发全局 ru?.("key") 跳转。
  2. Nj（POST /api/models/test）支持第 3 个参数传入所选 Key 的完整密钥串。
  3. rk 弹窗新增「API Key」选择行：拉取 /api/model-access/keys 中已启用的 Key，适配当前模型/提供商的
     排前面并优先选中，支持随时换 Key、记忆上次选择、失效自动回退，以及没有可用 Key 时的明确提示。

用法：
  python3 scripts/ci/patch_mobile_ui.py [mobile.js 路径]
  - 不传路径时自动在 rootfs/app/ui/m/mobile.js 与 rootfs/ui/m/mobile.js 中查找。
  - 幂等：已打过补丁时直接跳过；锚点数量不是预期 1 次时报错退出，避免上游改版后静默打坏 bundle。
"""
import os
import shutil
import subprocess
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
REPO_ROOT = os.path.normpath(os.path.join(HERE, "..", ".."))
MARKER = "__AG2A_MOBILE_TEST_KEY_FIX_V1__"
STORE_KEY = "agent2api.mobile-model-test-key"

ANCHOR_OP_HEADERS_OLD = (
    'const y=ou();s.apiKey!==void 0&&(y["x-api-key"]=s.apiKey,'
    "y.Authorization=`Bearer ${s.apiKey}`);"
)
ANCHOR_OP_HEADERS_NEW = (
    'const y=ou();s.apiKey!==void 0&&(y["x-api-key"]=s.apiKey,'
    "y.Authorization=`Bearer ${s.apiKey}`),s.gatewayKey!==void 0&&(y[\"x-api-key\"]=s.gatewayKey);"
)

ANCHOR_OP_401_OLD = 'else C==="invalid_api_key"&&s.apiKey===void 0&&ru?.("key")'
ANCHOR_OP_401_NEW = (
    'else C==="invalid_api_key"&&s.apiKey===void 0&&s.gatewayKey===void 0&&ru?.("key")'
)

ANCHOR_NJ_OLD = (
    'function Nj(n,s){return ye("/api/models/test",{method:"POST",body:n,signal:s})}'
)
ANCHOR_NJ_NEW = (
    'function Nj(n,s,o){return ye("/api/models/test",'
    '{method:"POST",body:n,signal:s,...o?{gatewayKey:o}:{}})}'
)

RK_START = "function rk({model:n,onClose:s}){"
RK_END = "function ok({onClose:n}){"

# 使用 bundle 同作用域内已有组件/工具：
#   m(React)、a(jsx runtime)、st(弹窗 Sheet)、Me(卡片 section)、xn(提供商图标)、Ze(提供商名)、
#   dn(分段按钮)、Ae(徽标)、Ie(图标)、N(toast)、nk(结果图片列表)、ek(参考图编辑)、Ar(耗时格式化)、
#   ye(请求封装)、Nj(/api/models/test 封装)、et(底部选项选择器 Sheet，内部走 createPortal)。
NEW_RK = r'''function rk({model:n,onClose:s}){
/*__AG2A_MOBILE_TEST_KEY_FIX_V1__*/
const STORE_KEY="__STORE_KEY__",PROMPT_TEXT="你好，请用一句话回答1+1等于几？",PROMPT_IMG="一只坐在窗台晒太阳的橘猫",PROMPT_EDIT="把画面改成温暖的日落色调";
const PROTO_CHAT=[{id:"chat_completions",label:"OpenAI Chat"},{id:"responses",label:"Responses"},{id:"anthropic",label:"Anthropic"},{id:"gemini",label:"Gemini"}],PROTO_EMB=[{id:"embeddings",label:"Embeddings"}],PROTO_RERANK=[{id:"rerank",label:"Rerank"}],PROTO_DEC=[{id:"decisions",label:"Decisions"},{id:"systemone",label:"System One"}];
const modelId=n.id||n.name||"",provId=n.provider||"",isImg=n.kind==="image"||n.supports_image_generation===!0||n.supports_image_editing===!0||n.effectiveProtocol==="images",canGen=isImg&&(n.supports_image_generation===!0||n.supports_image_generation!==!1&&n.supports_image_editing!==!0),canEdit=isImg&&n.supports_image_editing===!0,isImgOnly=isImg&&!canGen&&!canEdit,isEmb=n.kind==="embedding"||n.supports_embeddings===!0,isRerank=n.kind==="rerank"||n.supports_rerank===!0,isDec=n.kind==="decision"||n.supports_decisions===!0;
const imgOpts=[...canGen?[{id:"images_generations",label:"图片生成"}]:[],...canEdit?[{id:"images_edits",label:"图片编辑"}]:[]];
const initProto=isImg?canGen?"images_generations":"images_edits":isEmb?"embeddings":isRerank?"rerank":isDec?"decisions":"chat_completions";
const defaultPrompt=p=>p==="images_generations"?PROMPT_IMG:p==="images_edits"?PROMPT_EDIT:isEmb?"你好":isRerank?"人工智能":isDec?"订单破损，请尽快退款":PROMPT_TEXT;
const[curProto,setProto]=m.useState(()=>initProto),[promptText,setPrompt]=m.useState(()=>defaultPrompt(initProto)),[imgSize,setImgSize]=m.useState(""),[refImages,setRefImages]=m.useState([]),[sending,setSending]=m.useState(!1),[result,setResult]=m.useState(null);
const[keyList,setKeyList]=m.useState([]),[keysReady,setKeysReady]=m.useState(!1),[keysLoading,setKeysLoading]=m.useState(!1),[keysErr,setKeysErr]=m.useState(""),[keyId,setKeyId]=m.useState(""),[pickerOpen,setPickerOpen]=m.useState(!1),[reloadTick,setReloadTick]=m.useState(0);
const editing=canEdit&&curProto==="images_edits";
m.useEffect(()=>{setProto(initProto),setPrompt(defaultPrompt(initProto)),setImgSize(""),setRefImages([]),setResult(null)},[modelId,provId,initProto]);
function listModeList(v){return Array.isArray(v)?v.filter(x=>typeof x==="string"):[]}
function fitsKey(k){const match=(arr,v)=>!arr.length||arr.some(x=>String(x).trim().toLowerCase()===String(v||"").trim().toLowerCase());return match(k.allowedModels,modelId)&&match(k.allowedProviders,provId)}
function scopeText(k){return k.allowedProviders.length?`限 ${k.allowedProviders.length} 个提供商`:"全提供商可用"}
m.useEffect(()=>{let alive=!0;(async()=>{setKeysLoading(!0),setKeysErr("");try{const res=await ye("/api/model-access/keys");if(!alive)return;const raw=Array.isArray(res?.keys)?res.keys:Array.isArray(res?.data?.keys)?res.data.keys:[];const list=raw.filter(k=>k&&k.enabled!==!1&&typeof k.id==="string"&&k.id&&typeof k.key==="string"&&k.key).map(k=>({id:k.id,name:typeof k.name==="string"?k.name:"",key:k.key,masked:typeof k.masked==="string"?k.masked:"",allowedProviders:listModeList(k.allowedProviders),allowedModels:listModeList(k.allowedModels)}));list.sort((a,b)=>Number(fitsKey(b))-Number(fitsKey(a)));setKeyList(list),setKeysReady(!0);let saved="";try{saved=localStorage.getItem(STORE_KEY)||""}catch{}const chosen=list.find(k=>k.id===keyId&&fitsKey(k))||list.find(k=>k.id===saved&&fitsKey(k))||list.find(k=>fitsKey(k))||list[0];setKeyId(chosen?chosen.id:"")}catch(e){if(alive){setKeysErr(e instanceof Error?e.message:String(e)),setKeysReady(!0)}}finally{if(alive)setKeysLoading(!1)}})();return()=>{alive=!1}},[modelId,provId,reloadTick]);
function chooseKey(id){setKeyId(id);try{localStorage.setItem(STORE_KEY,id)}catch{}}
function onProtoChange(p){const d=defaultPrompt(curProto);setProto(p),(!promptText.trim()||promptText.trim()===d)&&setPrompt(defaultPrompt(p))}
const selectedKey=keyList.find(k=>k.id===keyId)||null;
const sendTest=async()=>{if(!modelId||!provId||sending||isImgOnly)return;if(editing&&!refImages.length){N.toast("图片编辑需要至少选择 1 张参考图","danger");return}if(!selectedKey){N.toast("请先选择一把已启用的 API Key","danger");return}if(!fitsKey(selectedKey)){N.toast("所选 Key 未授权当前模型或提供商，请换一把 Key","danger");return}setSending(!0),setResult(null);try{const proto= isImg?curProto==="images_edits"&&canEdit?"images_edits":canGen?"images_generations":"images_edits":isEmb?"embeddings":isRerank?"rerank":isDec?curProto==="systemone"?"systemone":"decisions":curProto;const res=await Nj({provider:provId,model:modelId,prompt:promptText.trim()||defaultPrompt(proto),protocol:proto,...isImg&&imgSize?{size:imgSize}:{},...proto==="images_edits"?{images:refImages}:{}},void 0,selectedKey.key);setResult(res)}catch(e){setResult({ok:!1,error:e instanceof Error?e.message:"请求失败"})}finally{setSending(!1)}};
const outImages=Array.isArray(result?.images)?result.images:[],durMs=result?.durationMs??result?.duration_ms,hitAcc=result?.accountName||result?.account_name||result?.accountId||result?.account_id,okFlag=!!(result&&!result.error&&(result.ok||result.success||result.reply||result.content||outImages.length>0));
const keyLabel=selectedKey?`${selectedKey.name||selectedKey.id}${selectedKey.masked?` (${selectedKey.masked})`:""}`:keysLoading?"正在读取已启用的 API Key…":"请选择 API Key";
const pickerOptions=keyList.map(k=>({value:k.id,label:`${k.name||k.id}${k.masked?` · ${k.masked}`:""}`,subtitle:`${scopeText(k)}${fitsKey(k)?"":" · 未授权当前模型/提供商"}`,badge:fitsKey(k)?"适用":void 0}));
return a.jsxs(st,{open:!0,title:"在线模型连通测试",onClose:s,children:[
  a.jsxs(Me,{children:[
    a.jsxs("div",{style:{display:"flex",alignItems:"center",gap:12},children:[
      a.jsx(xn,{provider:provId,label:n.providerLabel,size:42}),
      a.jsxs("div",{style:{minWidth:0,flex:1},children:[
        a.jsx("div",{className:"fc-mono",style:{fontSize:14.5,fontWeight:700,overflow:"hidden",textOverflow:"ellipsis",whiteSpace:"nowrap"},children:modelId}),
        a.jsx("div",{style:{fontSize:12.5,color:"var(--fc-text-secondary)"},children:Ze(provId,n.providerLabel)})
      ]})
    ]}),
    isImgOnly?a.jsx("div",{className:"fc-inner-block",style:{color:"var(--fc-danger)",fontSize:12.5},children:"该提供商当前未启用图片生成或图片编辑通道，请检查并更新提供商插件。"}):a.jsxs("div",{style:{display:"flex",flexDirection:"column",gap:6},children:[
      a.jsx("span",{style:{fontSize:12,fontWeight:600,color:"var(--fc-text-secondary)"},children:"调用协议"}),
      a.jsx(dn,{inCard:!0,options:isImg?imgOpts:isEmb?PROTO_EMB:isRerank?PROTO_RERANK:isDec?PROTO_DEC:PROTO_CHAT,value:curProto,onChange:onProtoChange})
    ]}),
    a.jsxs("div",{style:{display:"flex",flexDirection:"column",gap:6},children:[
      a.jsxs("div",{style:{display:"flex",alignItems:"center",justifyContent:"space-between",gap:8},children:[
        a.jsx("span",{style:{fontSize:12,fontWeight:600,color:"var(--fc-text-secondary)"},children:"API Key"}),
        a.jsx("button",{type:"button",className:"fc-btn is-sm is-pill",style:{padding:"2px 10px",fontSize:12},disabled:keysLoading||sending,onClick:()=>setReloadTick(t=>t+1),children:keysLoading?"加载中…":"刷新"})
      ]}),
      a.jsxs("button",{type:"button",className:"fc-input",style:{display:"flex",alignItems:"center",justifyContent:"space-between",gap:10,width:"100%",textAlign:"left",cursor:"pointer",height:"auto",minHeight:40},disabled:sending||isImgOnly,onClick:()=>setPickerOpen(!0),children:[
        a.jsx("span",{style:{overflow:"hidden",textOverflow:"ellipsis",whiteSpace:"nowrap",flex:1},children:keyLabel}),
        a.jsx("span",{style:{color:"var(--fc-text-secondary)",flexShrink:0},children:"▾"})
      ]}),
      keysErr?a.jsxs("div",{style:{fontSize:12,color:"var(--fc-danger)",display:"flex",gap:8,alignItems:"center"},children:[a.jsx("span",{children:"读取 Key 失败："+keysErr}),a.jsx("button",{type:"button",className:"fc-btn is-sm is-pill",onClick:()=>setReloadTick(t=>t+1),children:"重试"})]}):null,
      !keysErr&&keysReady&&keyList.length===0?a.jsx("div",{style:{fontSize:12,color:"var(--fc-danger)"},children:"没有已启用的 API Key，请先在「Key」页创建并启用"}):null,
      selectedKey&&!fitsKey(selectedKey)?a.jsx("div",{style:{fontSize:12,color:"var(--fc-danger)"},children:"所选 Key 未授权当前模型或提供商，请点击上方重新选择"}):null,
      !selectedKey&&keysReady&&keyList.length>0?a.jsx("div",{style:{fontSize:12,color:"var(--fc-text-secondary)"},children:"测试请求将使用所选 Key 鉴权并记录 Key 名称"}):null
    ]}),
    a.jsx("textarea",{className:"fc-textarea",rows:2,value:promptText,onChange:e=>setPrompt(e.target.value),placeholder:isImg?editing?"输入图片编辑指令…":"输入生图提示词…":isEmb?"输入测试文本…":isRerank?"输入测试查询语句…":isDec?"输入待评估材料…":"输入测试提示词…"}),
    isImg&&!isImgOnly?a.jsx(ek,{editing,size:imgSize,onSizeChange:setImgSize,images:refImages,onImagesChange:setRefImages}):null,
    a.jsxs("button",{type:"button",className:"fc-btn is-primary",disabled:sending||isImgOnly||editing&&!refImages.length||!selectedKey,onClick:sendTest,children:[
      a.jsx(Ie,{name:"bolt",size:16}),
      a.jsx("span",{children:sending?(isImg?"正在等待上游出图…":"正在请求上游模型…"):"发送测试请求"})
    ]})
  ]}),
  result?a.jsxs(Me,{children:[
    a.jsxs("div",{style:{display:"flex",alignItems:"center",justifyContent:"space-between",gap:8},children:[
      a.jsx("span",{style:{fontSize:14,fontWeight:700},children:"测试结果"}),
      a.jsxs("div",{style:{display:"flex",gap:6},children:[durMs!==void 0?a.jsx(Ae,{children:Ar(durMs)}):null,a.jsx(Ae,{tone:okFlag?"success":"danger",children:okFlag?"连通正常":"调用失败"})]})
    ]}),
    hitAcc?a.jsx("div",{style:{fontSize:12,color:"var(--fc-text-secondary)"},children:["命中账号：",hitAcc]}):null,
    result.error?a.jsx("div",{className:"fc-inner-block",style:{color:"var(--fc-danger)",fontSize:13,wordBreak:"break-word"},children:result.error}):null,
    result.reasoning?a.jsx("div",{className:"fc-inner-block",style:{fontSize:12.5,color:"var(--fc-text-secondary)",whiteSpace:"pre-wrap",wordBreak:"break-word"},children:["思考过程：",result.reasoning]}):null,
    outImages.length>0?a.jsx(nk,{images:outImages}):result.reply||result.content?a.jsx("div",{className:"fc-inner-block",style:{fontSize:13.5,color:"var(--fc-text)",whiteSpace:"pre-wrap",wordBreak:"break-word"},children:result.reply||result.content}):null
  ]}):null,
  a.jsx(et,{open:pickerOpen,title:"选择测试用的 API Key",searchable:!0,searchPlaceholder:"搜索 Key 名称或掩码",emptyTitle:"没有已启用的 API Key",options:pickerOptions,value:keyId,onSelect:chooseKey,onClose:()=>setPickerOpen(!1)})
]})}
'''.replace("__STORE_KEY__", STORE_KEY)


def replace_once(text, old, new, label):
    count = text.count(old)
    if count != 1:
        sys.exit(f"锚点 [{label}] 匹配次数为 {count}（预期 1），上游代码可能已变动，停止打补丁以免产出坏包")
    return text.replace(old, new, 1)


def patch_file(path):
    with open(path, "r", encoding="utf-8") as f:
        src = f.read()

    if MARKER in src:
        print(f"已包含补丁标记，跳过: {path}")
        return False

    src = replace_once(src, ANCHOR_OP_HEADERS_OLD, ANCHOR_OP_HEADERS_NEW, "Op headers")
    src = replace_once(src, ANCHOR_OP_401_OLD, ANCHOR_OP_401_NEW, "Op 401 redirect")
    src = replace_once(src, ANCHOR_NJ_OLD, ANCHOR_NJ_NEW, "Nj")

    if src.count(RK_START) != 1 or src.count(RK_END) != 1:
        sys.exit("rk/ok 函数边界锚点数量异常，停止打补丁")
    i = src.index(RK_START)
    j = src.index(RK_END)
    if j <= i:
        sys.exit("rk 与 ok 边界顺序异常")
    src = src[:i] + NEW_RK + src[j:]

    node = shutil.which("node")
    if node:
        # 语法校验：先写临时文件用 node --check 验证（node --check 支持 ESM/脚本语法）
        tmp_check = path + ".patch-check.mjs"
        try:
            with open(tmp_check, "w", encoding="utf-8") as f:
                f.write(src)
            subprocess.run([node, "--check", tmp_check], check=True)
        finally:
            if os.path.exists(tmp_check):
                os.remove(tmp_check)

    with open(path, "w", encoding="utf-8") as f:
        f.write(src)
    print(f"手机面板测试 Key 补丁已写入: {path}（{len(src)} 字符）")
    return True


def main():
    if len(sys.argv) > 1:
        target = sys.argv[1]
        if not os.path.isfile(target):
            sys.exit(f"找不到目标文件: {target}")
        patch_file(target)
        return

    candidates = [
        os.path.join(REPO_ROOT, "rootfs", "app", "ui", "m", "mobile.js"),
        os.path.join(REPO_ROOT, "rootfs", "ui", "m", "mobile.js"),
    ]
    found = [p for p in candidates if os.path.isfile(p)]
    if not found:
        sys.exit("找不到 rootfs 里的手机面板 m/mobile.js（rootfs 尚未抽取？）")
    for p in found:
        patch_file(p)


if __name__ == "__main__":
    main()

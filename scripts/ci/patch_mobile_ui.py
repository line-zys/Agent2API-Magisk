#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""给上游运行体里的手机面板（ui/m/mobile.js）打「模型连通测试可选 API Key」补丁。

⚠ 上游 3.7.9 起已原生实现这套能力（Key 选择器 + 记忆 + 权限校验 + 显式传 Key +
  401 不跳走），本脚本会正向检测并**直接跳过**，不再硬打。保留补丁是为了兼容
  3.7.8 及更早的运行体（钉版回退时仍需要）。

背景（上游 3.7.4 / 3.7.5 现状）：
  - 手机面板「在线模型连通测试」弹窗没有 Key 选择器，调 /api/models/test 也不传所选 Key；
  - 全局请求函数会从本地缓存塞一个旧的 x-api-key，一旦该 Key 被删/停用，后端就返回
    「所选 API Key 已失效、停用或不可用」，并且 401 invalid_api_key 时会触发全局跳转 Key 页。

补丁做法（自适应压缩变量名，已验证兼容上游 3.7.4 与 3.7.5，只改前端静态 JS）：
  不硬编码混淆后的函数名/变量名，而是用语义锚点在目标 bundle 里动态提取：
    - 请求头构造处的变量名、401 invalid_api_key 的全局跳转函数名；
    - /api/models/test 的请求封装函数名与其内部 fetch 封装名；
    - 测试弹窗函数边界、React 变量、jsx 运行时变量、toast 对象、底部选择器组件 et、Sheet 组件 st。
  然后在原弹窗基础上做微创注入：插入 Hooks 状态与底部 Key 选择行、给发送按钮加禁用条件、
  发送前校验所选 Key 并把其完整密钥作为 gatewayKey 传给请求封装（只覆盖 x-api-key 头）。

  脚本幂等（带补丁标记时直接跳过）；任何锚点缺失或不唯一都会直接报错退出，绝不静默产出坏包。

用法：
  python3 scripts/ci/patch_mobile_ui.py [mobile.js 路径]
  - 不传路径时自动在 rootfs/app/ui/m/mobile.js 与 rootfs/ui/m/mobile.js 中查找。
"""
import os
import re
import shutil
import subprocess
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
REPO_ROOT = os.path.normpath(os.path.join(HERE, "..", ".."))
MARKER = "__AG2A_MOBILE_TEST_KEY_FIX_V2__"
STORE_KEY = "agent2api.mobile-model-test-key"


def unique_re(pattern, text, label, flags=0):
    matches = list(re.finditer(pattern, text, flags))
    if len(matches) != 1:
        sys.exit(f"锚点正则 [{label}] 匹配次数为 {len(matches)}（预期 1），上游代码可能已变动，停止打补丁")
    return matches[0]


def consistent_var(pattern, text, label):
    """提取标识符：允许多次匹配（如多处 useState），但捕获到的变量名必须全部一致。"""
    vals = {m.group(1) for m in re.finditer(pattern, text)}
    if len(vals) != 1:
        sys.exit(f"标识符锚点 [{label}] 提取结果不一致: {vals}")
    return next(iter(vals))


def insert_call_third_arg(fn_body, call_prefix, extra_args, label):
    """把 `await fn({...})` 形式的第一个调用参数列表末尾追加 extra_args（按括号配对找右括号）。"""
    idx = fn_body.find(call_prefix)
    if idx < 0 or fn_body.count(call_prefix) != 1:
        sys.exit(f"{label} 调用点数量异常（{fn_body.count(call_prefix)}），停止打补丁")
    open_pos = idx + len(call_prefix) - 1  # 指向 '('
    depth = 0
    quote = None
    esc = False
    for pos in range(open_pos, len(fn_body)):
        ch = fn_body[pos]
        if quote:
            if esc:
                esc = False
            elif ch == "\\":
                esc = True
            elif ch == quote:
                quote = None
            continue
        if ch in ("'", '"', "`"):
            quote = ch
            continue
        if ch == "(":
            depth += 1
        elif ch == ")":
            depth -= 1
            if depth == 0:
                return fn_body[:pos] + extra_args + fn_body[pos:]
    sys.exit(f"{label} 调用括号未闭合，停止打补丁")


# 在弹窗 `return` 之前注入的 Hooks / 状态 / 辅助函数。变量统一用 ag 前缀避免与压缩短变量重名。
PRE_RETURN_TMPL = r'''
const [agKeyList,setAgKeyList]=__R__.useState([]),[agKeysReady,setAgKeysReady]=__R__.useState(!1),[agKeysLoading,setAgKeysLoading]=__R__.useState(!1),[agKeysErr,setAgKeysErr]=__R__.useState(""),[agKeyId,setAgKeyId]=__R__.useState(""),[agPickerOpen,setAgPickerOpen]=__R__.useState(!1),[agReload,setAgReload]=__R__.useState(0);
const agMid=__MV__.id||__MV__.name||"",agProv=__MV__.provider||"";
function agStrArr(v){return Array.isArray(v)?v.filter(x=>typeof x==="string"):[]}
function agFits(k){const match=(arr,v)=>!arr.length||arr.some(x=>String(x).trim().toLowerCase()===String(v||"").trim().toLowerCase());return match(k.allowedModels,agMid)&&match(k.allowedProviders,agProv)}
function agScope(k){return k.allowedProviders.length?`限 ${k.allowedProviders.length} 个提供商`:"全提供商可用"}
__R__.useEffect(()=>{let alive=!0;(async()=>{setAgKeysLoading(!0),setAgKeysErr("");try{const res=await __YE__("/api/model-access/keys");if(!alive)return;const raw=Array.isArray(res?.keys)?res.keys:Array.isArray(res?.data?.keys)?res.data.keys:[];const list=raw.filter(k=>k&&k.enabled!==!1&&typeof k.id==="string"&&k.id&&typeof k.key==="string"&&k.key).map(k=>({id:k.id,name:typeof k.name==="string"?k.name:"",key:k.key,masked:typeof k.masked==="string"?k.masked:"",allowedProviders:agStrArr(k.allowedProviders),allowedModels:agStrArr(k.allowedModels)}));list.sort((a,b)=>Number(agFits(b))-Number(agFits(a)));setAgKeyList(list),setAgKeysReady(!0);let saved="";try{saved=localStorage.getItem("__STORE__")||""}catch{}const chosen=list.find(k=>k.id===agKeyId&&agFits(k))||list.find(k=>k.id===saved&&agFits(k))||list.find(k=>agFits(k))||list[0];setAgKeyId(chosen?chosen.id:"")}catch(e){if(alive){setAgKeysErr(e instanceof Error?e.message:String(e)),setAgKeysReady(!0)}}finally{if(alive)setAgKeysLoading(!1)}})();return()=>{alive=!1}},[agMid,agProv,agReload]);
function agChoose(id){setAgKeyId(id);try{localStorage.setItem("__STORE__",id)}catch{}}
const agSelected=agKeyList.find(k=>k.id===agKeyId)||null,agKeyLabel=agSelected?`${agSelected.name||agSelected.id}${agSelected.masked?` (${agSelected.masked})`:""}`:agKeysLoading?"正在读取已启用的 API Key…":"请选择 API Key";
const agPickerOpts=agKeyList.map(k=>({value:k.id,label:`${k.name||k.id}${k.masked?` · ${k.masked}`:""}`,subtitle:`${agScope(k)}${agFits(k)?"":" · 未授权当前模型/提供商"}`,badge:agFits(k)?"适用":void 0}));
'''

# 插在 textarea 前面的 Key 选择 UI 块（末尾附带 et 底部选择器，et 内部是 createPortal 到 body，放这里不影响布局）
KEY_UI_TMPL = r'''__A__.jsxs("div",{style:{display:"flex",flexDirection:"column",gap:6},children:[
  __A__.jsxs("div",{style:{display:"flex",alignItems:"center",justifyContent:"space-between",gap:8},children:[
    __A__.jsx("span",{style:{fontSize:12,fontWeight:600,color:"var(--fc-text-secondary)"},children:"API Key"}),
    __A__.jsx("button",{type:"button",className:"fc-btn is-sm is-pill",style:{padding:"2px 10px",fontSize:12},disabled:agKeysLoading,onClick:()=>setAgReload(t=>t+1),children:agKeysLoading?"加载中…":"刷新"})
  ]}),
  __A__.jsxs("button",{type:"button",className:"fc-input",style:{display:"flex",alignItems:"center",justifyContent:"space-between",gap:10,width:"100%",textAlign:"left",cursor:"pointer",height:"auto",minHeight:40},disabled:agKeysLoading,onClick:()=>setAgPickerOpen(!0),children:[
    __A__.jsx("span",{style:{overflow:"hidden",textOverflow:"ellipsis",whiteSpace:"nowrap",flex:1},children:agKeyLabel}),
    __A__.jsx("span",{style:{color:"var(--fc-text-secondary)",flexShrink:0},children:"▾"})
  ]}),
  agKeysErr?__A__.jsxs("div",{style:{fontSize:12,color:"var(--fc-danger)"},children:["读取 Key 失败：",agKeysErr,"（可点右上角刷新重试）"]}):null,
  !agKeysErr&&agKeysReady&&agKeyList.length===0?__A__.jsx("div",{style:{fontSize:12,color:"var(--fc-danger)"},children:"没有已启用的 API Key，请先在「Key」页创建并启用"}):null,
  agSelected&&!agFits(agSelected)?__A__.jsx("div",{style:{fontSize:12,color:"var(--fc-danger)"},children:"所选 Key 未授权当前模型或提供商，请点击上方重新选择"}):null,
  __A__.jsx(__PICKER__,{open:agPickerOpen,title:"选择测试用的 API Key",searchable:!0,searchPlaceholder:"搜索 Key 名称或掩码",emptyTitle:"没有已启用的 API Key",options:agPickerOpts,value:agKeyId,onSelect:agChoose,onClose:()=>setAgPickerOpen(!1)})
]}),
'''


def upstream_has_native_key_picker(src):
    """上游是否已原生实现「测试可选 API Key」。

    3.7.9 起上游自己做了这套（Key 选择器 + 记忆 + 权限校验 + 显式传 Key + 401 不跳走），
    我们的补丁就成了多余，硬打还会因为锚点变动直接构建失败。

    ⛔ 不能写成「锚点找不到就跳过」——那会静默产出没补丁的坏包。这里必须**正向证明**
       上游具备这三项能力才跳过；证明不了仍然走原来的严格锚点流程，失配就报错。
    用语义特征而不是压缩后的变量名，跨版本重命名不影响判定。
    """
    # 1) /api/models/test 的封装把 apiKey 透传下去
    helper = any(
        "apiKey" in src[max(0, m.start() - 320):m.end() + 320]
        for m in re.finditer(r'"/api/models/test",\{method:"POST"', src)
    )
    # 2) 401 invalid_api_key 时已按 apiKey 判定，不再无条件跳 Key 页
    guard = re.search(r'\.apiKey===void 0&&\w+\?\.\("key"\)', src) is not None
    # 3) 弹窗发送时显式带上所选 Key
    call = re.search(r'\{apiKey:[\w?.]+\}', src) is not None
    return helper and guard and call


def patch_mobile_js(src):
    if MARKER in src:
        return src, False
    if upstream_has_native_key_picker(src):
        return src, False

    # 1) 请求头：支持 gatewayKey（只覆盖 x-api-key，不动面板 Authorization）
    # 选项参数名在不同上游版本可能是 s / l 等，统一用捕获组适配
    hdr_pat = r'(\w+)\.apiKey!==void 0&&\((\w+)\["x-api-key"\]=\1\.apiKey,(\w+)\.Authorization=`Bearer \$\{\1\.apiKey\}`\)'
    m_hdr = unique_re(hdr_pat, src, "Op headers")
    opt_var = m_hdr.group(1)
    hvar = m_hdr.group(2)
    src = src[:m_hdr.end()] + f',{opt_var}.gatewayKey!==void 0&&({hvar}["x-api-key"]={opt_var}.gatewayKey)' + src[m_hdr.end():]

    # 2) 401 invalid_api_key 时若已指定 gatewayKey，不触发全局跳 Key 页
    m_401 = unique_re(r'(\w+)\.apiKey===void 0&&(\w+)\?\.\("key"\)', src, "Op 401 redirect")
    opt2 = m_401.group(1)
    new_401 = f'{opt2}.apiKey===void 0&&{opt2}.gatewayKey===void 0&&{m_401.group(2)}?.("key")'
    src = src[:m_401.start()] + new_401 + src[m_401.end():]

    # 3) /api/models/test 封装函数支持第 3 个参数 gatewayKey
    m_tfn = unique_re(
        r'function (\w+)\((\w+),(\w+)\)\{return (\w+)\("/api/models/test",\{method:"POST",body:(\w+),signal:(\w+)\}\)\}',
        src, "models/test helper"
    )
    tfn_name, ye_name = m_tfn.group(1), m_tfn.group(4)
    if m_tfn.group(2) != m_tfn.group(5) or m_tfn.group(3) != m_tfn.group(6):
        sys.exit("models/test helper 参数名与 body/signal 不一致，停止打补丁")
    p1, p2 = m_tfn.group(2), m_tfn.group(3)
    new_tfn = (
        'function ' + tfn_name + '(' + p1 + ',' + p2 + ',o){return ' + ye_name + '("/api/models/test",'
        '{method:"POST",body:' + p1 + ',signal:' + p2 + ',...o?{gatewayKey:o}:{}})}'
    )
    src = src[:m_tfn.start()] + new_tfn + src[m_tfn.end():]

    # 4) 测试弹窗微创注入
    m_modal = unique_re(
        r'function (\w+)\(\{model:([a-zA-Z_$]+),onClose:([a-zA-Z_$]+)\}\)\{',
        src, "test modal start"
    )
    mv_name = m_modal.group(2)
    start = m_modal.start()
    nxt = re.search(r'function [A-Za-z_$][\w$]*\(', src[start + 10:])
    if not nxt:
        sys.exit("弹窗函数之后找不到下一个函数边界，停止打补丁")
    end = start + 10 + nxt.start()
    mod = src[start:end]
    if not mod.endswith("})}"):
        sys.exit(f"弹窗函数结尾异常（{mod[-30:]}），停止打补丁")
    if 'title:"在线模型连通测试"' not in mod:
        sys.exit("定位到的弹窗函数不含「在线模型连通测试」，停止打补丁")

    # 弹窗内部依赖的标识符全部现场从原文提取
    a_var = consistent_var(r'(\w+)\.jsx\("textarea",\{className:"fc-textarea"', mod, "jsx var")
    r_var = consistent_var(r'(\w+)\.useState\(', mod, "React var")
    st_var = unique_re(r'return \w+\.jsxs\((\w+),\{open:!0,title:"在线模型连通测试"', mod, "sheet var").group(1)
    toast_var = consistent_var(r'(\w+)\.toast\("图片编辑需要至少选择 1 张参考图"', mod, "toast var")
    picker_var = consistent_var(r'jsx\((\w+),\{open:\w+,title:"选择目标模型"', src, "picker component")

    # 4a. 发送按钮在无选中 Key 时禁用
    mb = unique_re(r'className:"fc-btn is-primary",disabled:([^,]+),onClick', mod, "primary send button")
    mod = mod[:mb.start()] + f'className:"fc-btn is-primary",disabled:({mb.group(1)}||!agSelected),onClick' + mod[mb.end():]

    # 4b. 在提示词 textarea 前插入 API Key 选择 UI
    ta_anchor = a_var + '.jsx("textarea",{className:"fc-textarea"'
    ta_pos = unique_re(re.escape(ta_anchor), mod, "textarea anchor").start()
    ui_block = (
        KEY_UI_TMPL.replace("__A__", a_var)
        .replace("__PICKER__", picker_var)
        .replace("\n", "")
    )
    mod = mod[:ta_pos] + ui_block + mod[ta_pos:]

    # 4c. 在测试请求调用上追加第 3 个参数（所选 Key 的密钥）
    mod = insert_call_third_arg(mod, f"await {tfn_name}(", ",void 0,agSelected.key", "test request call")

    # 4d. 在发送 async 函数最开头注入 Key 校验（在任何 loading 置 true 之前）
    mh = unique_re(r'\w+=async\(\)=>\{if\(', mod, "send async handler")
    guard = (
        f'if(!agSelected){{{toast_var}.toast("请先选择一把已启用的 API Key","danger");return}}'
        f'if(!agFits(agSelected)){{{toast_var}.toast("所选 Key 未授权当前模型或提供商，请换一把 Key","danger");return}}'
    )
    insert_pos = mh.end() - len("if(")  # 把 guard 放到 `{` 与 `if(` 之间
    mod = mod[:insert_pos] + guard + mod[insert_pos:]

    # 4e. 在弹窗 return 前插入 Hooks / 状态
    ret_anchor = f'return {a_var}.jsxs({st_var},{{open:!0,title:"在线模型连通测试"'
    ret_pos = unique_re(re.escape(ret_anchor), mod, "modal return anchor").start()
    pre_js = (
        f'/*{MARKER}*/'
        + PRE_RETURN_TMPL
        .replace("__R__", r_var)
        .replace("__MV__", mv_name)
        .replace("__YE__", ye_name)
        .replace("__STORE__", STORE_KEY)
    )
    # 压缩换行（保持 // 行注释不存在，模板里只有 /* */ 块注释）
    pre_js = " ".join(line.strip() for line in pre_js.splitlines())
    mod = mod[:ret_pos] + pre_js + mod[ret_pos:]

    src = src[:start] + mod + src[end:]
    return src, True


def patch_file(path):
    with open(path, "r", encoding="utf-8") as f:
        src = f.read()

    out, changed = patch_mobile_js(src)
    if not changed:
        if MARKER in src:
            print(f"已包含补丁标记，跳过: {path}")
        else:
            print(f"上游已原生支持测试选 API Key，无需补丁，跳过: {path}")
        return False

    node = shutil.which("node")
    if node:
        tmp_check = path + ".patch-check.mjs"
        try:
            with open(tmp_check, "w", encoding="utf-8") as f:
                f.write(out)
            subprocess.run([node, "--check", tmp_check], check=True)
        finally:
            if os.path.exists(tmp_check):
                os.remove(tmp_check)

    with open(path, "w", encoding="utf-8") as f:
        f.write(out)
    print(f"手机面板测试 Key 补丁已写入: {path}（{len(out)} 字符）")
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

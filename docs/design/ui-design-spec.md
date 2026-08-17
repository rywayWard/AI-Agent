# Notion/LifeOS 风格 UI 设计规范

> 版本：1.0 | 日期：2026-08-13
> 设计理念：内容优先、极简克制、温暖中性、功能即美学

---

## 1. 配色系统 (Color System)

### 1.1 背景色 (Backgrounds)

| Token | 色值 | 用途 |
|-------|------|------|
| `--bg-primary` | `#FFFFFF` | 主内容区、卡片背景 |
| `--bg-secondary` | `#FBFBFA` | 侧边栏、次要面板 |
| `--bg-tertiary` | `#F7F6F3` | 页面底色、代码块背景 |
| `--bg-hover` | `#F1F1EF` | hover 状态 |
| `--bg-active` | `#E8E7E3` | active/pressed 状态 |
| `--bg-selected` | `#E8F0FE` | 选中项（蓝色浅底） |

### 1.2 文字色 (Text)

| Token | 色值 | 用途 |
|-------|------|------|
| `--text-primary` | `#2C2C2A` | 标题、正文 |
| `--text-secondary` | `#5F5E5A` | 次要文字、描述 |
| `--text-tertiary` | `#9B9B9B` | 提示文字、placeholder |
| `--text-disabled` | `#C4C4C4` | 禁用状态 |
| `--text-inverse` | `#FFFFFF` | 反色文字 |

### 1.3 强调色 (Accent)

| Token | 色值 | 用途 |
|-------|------|------|
| `--accent-blue` | `#378ADD` | 主强调色、链接、Agent 标识 |
| `--accent-blue-light` | `#E8F0FE` | 蓝色浅底、选中态 |
| `--accent-green` | `#1D9E75` | 成功、在线、确认 |
| `--accent-green-light` | `#E1F5EE` | 绿色浅底 |
| `--accent-coral` | `#D85A30` | 警告、错误、重要 |
| `--accent-coral-light` | `#FAECE7` | 珊瑚浅底 |
| `--accent-purple` | `#7F77DD` | 特殊标记、Agent 类型 |
| `--accent-purple-light` | `#EEEDFE` | 紫色浅底 |
| `--accent-amber` | `#BA7517` | 提醒、进行中 |
| `--accent-amber-light` | `#FAEEDA` | 琥珀浅底 |

### 1.4 边框色 (Border)

| Token | 色值 | 用途 |
|-------|------|------|
| `--border-default` | `#E8E7E3` | 默认边框 |
| `--border-hover` | `#D3D1C7` | hover 边框 |
| `--border-focus` | `#378ADD` | focus 边框 |
| `--border-strong` | `#B4B2A9` | 强调边框 |

### 1.5 Agent 专属色

| Agent | 主色 | 浅底色 | 标识 |
|-------|------|--------|------|
| Love Master | `#E24B4A` | `#FCEBEB` | 恋爱 |
| Code Craftsman | `#378ADD` | `#E8F0FE` | 代码 |
| Scholar Agent | `#7F77DD` | `#EEEDFE` | 学术 |
| Super Agent | `#1D9E75` | `#E1F5EE` | 全能 |

---

## 2. 字体系统 (Typography)

### 2.1 字体族

```css
--font-sans: 'Inter', -apple-system, BlinkMacSystemFont, 'Segoe UI', 'PingFang SC', 'Microsoft YaHei', sans-serif;
--font-mono: 'JetBrains Mono', 'Fira Code', 'Consolas', monospace;
--font-serif: 'Noto Serif SC', 'Georgia', serif;
```

### 2.2 字号层级

| 层级 | 字号 | 行高 | 字重 | 用途 |
|------|------|------|------|------|
| H1 | 28px | 1.3 | 500 | 页面标题 |
| H2 | 22px | 1.3 | 500 | 区域标题 |
| H3 | 17px | 1.4 | 500 | 卡片标题 |
| H4 | 15px | 1.4 | 500 | 小标题 |
| Body | 15px | 1.6 | 400 | 正文 |
| Body-sm | 13px | 1.5 | 400 | 辅助文字 |
| Caption | 12px | 1.5 | 400 | 标注、时间戳 |
| Code | 13px | 1.6 | 400 | 代码块（font-mono） |

### 2.3 字重规范

- `400` — 常规正文
- `500` — 标题、强调
- 禁用 `600`、`700`、`800`、`900`（Notion 风格保持克制）

---

## 3. 间距体系 (Spacing)

基于 4px 基础网格：

| Token | 值 | 用途 |
|-------|------|------|
| `--space-1` | 4px | 图标与文字间距 |
| `--space-2` | 8px | 紧凑元素间距 |
| `--space-3` | 12px | 元素内间距 |
| `--space-4` | 16px | 卡片内间距 |
| `--space-5` | 24px | 区块间距 |
| `--space-6` | 32px | 大区块间距 |
| `--space-7` | 48px | 页面级间距 |
| `--space-8` | 64px | 最大间距 |

---

## 4. 圆角系统 (Border Radius)

| Token | 值 | 用途 |
|-------|------|------|
| `--radius-sm` | 4px | 小标签、badge |
| `--radius-md` | 6px | 按钮、输入框 |
| `--radius-lg` | 8px | 卡片、消息气泡 |
| `--radius-xl` | 12px | 大卡片、输入区 |
| `--radius-full` | 9999px | 头像、圆形按钮 |

---

## 5. 阴影系统 (Shadow)

Notion 风格极少使用阴影，仅用于浮层：

| Token | 值 | 用途 |
|-------|------|------|
| `--shadow-sm` | `0 1px 2px rgba(0,0,0,0.06)` | 轻微浮起 |
| `--shadow-md` | `0 2px 8px rgba(0,0,0,0.08)` | 下拉菜单 |
| `--shadow-lg` | `0 4px 16px rgba(0,0,0,0.12)` | 弹窗、模态框 |

> 常规卡片、按钮**不使用阴影**，仅靠边框和背景色区分层次。

---

## 6. 动画规范 (Motion)

| Token | 值 | 用途 |
|-------|------|------|
| `--duration-fast` | 150ms | hover、focus |
| `--duration-normal` | 200ms | 侧边栏展开、过渡 |
| `--duration-slow` | 300ms | 页面切换、模态框 |
| `--ease-default` | `cubic-bezier(0.4, 0, 0.2, 1)` | 通用缓动 |
| `--ease-in` | `cubic-bezier(0.4, 0, 1, 1)` | 进入 |
| `--ease-out` | `cubic-bezier(0, 0, 0.2, 1)` | 退出 |

---

## 7. 组件规范

### 7.1 侧边栏 (Sidebar)

- 宽度：240px（展开）/ 60px（折叠）
- 背景：`--bg-secondary` (#FBFBFA)
- 右边框：`1px solid --border-default`
- 导航项：32px 高，`--radius-md`，hover `--bg-hover`
- 选中项：`--bg-selected`（蓝色浅底）+ `--text-accent-blue`
- 过渡：`width 200ms --ease-default`

### 7.2 聊天消息 (Chat Message)

- 用户消息：右对齐，`--bg-tertiary` 底色，`--radius-lg`
- AI 消息：左对齐，`--bg-primary` 底色，`--radius-lg`
- Agent 思考/工具调用：`--accent-blue-light` 底色，`--radius-lg`，带折叠展开
- 代码块：`--bg-tertiary` 底色，`--radius-md`，`--font-mono`
- 时间戳：`--text-tertiary`，`--caption` 字号

### 7.3 输入框 (Input Area)

- 容器：`--radius-xl`，`1px solid --border-default`
- focus：`--border-focus` + `--shadow-sm`
- placeholder：`--text-tertiary`
- 发送按钮：圆形，`--accent-blue` 底色，白色箭头图标
- 高度：56px（含 padding）

### 7.4 按钮 (Button)

- 默认：透明底色，`1px solid --border-default`，`--radius-md`
- hover：`--bg-hover`，`--border-hover`
- 主按钮：`--accent-blue` 底色，白色文字
- 禁用：`--text-disabled`，`cursor: not-allowed`

### 7.5 Agent 卡片 (Agent Card)

- 背景：`--bg-primary`
- 边框：`1px solid --border-default`
- 左侧色条：4px 宽，对应 Agent 专属色
- 圆角：`--radius-lg`
- hover：`--bg-hover` + `--border-hover`
- 间距：`--space-4` 内边距

---

## 8. 图标系统

- 使用 Element Plus Icons（@element-plus/icons-vue）
- 默认尺寸：16px（导航）、20px（操作按钮）
- 颜色：继承文字色，或使用 `--text-tertiary`
- hover：`--text-secondary`

---

## 9. 响应式断点

| 断点 | 值 | 布局变化 |
|------|------|------|
| Desktop | >= 1024px | 侧边栏展开，完整布局 |
| Tablet | 768px - 1023px | 侧边栏折叠，可手动展开 |
| Mobile | < 768px | 侧边栏隐藏，汉堡菜单 |

---

## 10. 设计原则

1. **内容优先**：UI 元素服务于内容，不喧宾夺主
2. **极简克制**：能不用阴影就不用，能不用颜色就不用
3. **温暖中性**：暖灰调底色，避免纯冷灰
4. **功能即美学**：交互状态通过背景色变化体现，而非装饰
5. **一致性**：同一组件在不同页面表现一致
6. **可访问性**：文字对比度 >= 4.5:1，focus 状态清晰可见

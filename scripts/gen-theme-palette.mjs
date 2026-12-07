// 生成 Material 3 静态配色（浅色 / 深色），输出可直接粘进 app/src/main/java/com/solidplayer/ui/theme/Color.kt 的 Kotlin 代码。
//
// 用法（依赖装在仓库外的临时目录里，别把 node_modules 带进仓库）：
//
//   mkdir theme-gen && cd theme-gen
//   pnpm init && pnpm add @material/material-color-utilities@0.3.0
//   node <仓库>/scripts/gen-theme-palette.mjs "#4C6FBF" tonalSpot
//
// 只用官方算法库算一次；产物是**静态 hex**，写进源码后构建不再需要它（保持离线可构建）。
//
// 为什么锁 0.3.0：0.4.0 的 ESM 产物里有一处 import 漏了 .js 扩展名，Node 直接跑会
// ERR_MODULE_NOT_FOUND。脚本对 0.3.x（角色是静态属性）与 0.4.x（角色是实例方法）两种形态都做了兼容。
//
// 可选变体：tonalSpot（Android 12+ 动态取色默认用的那一种）/ content / fidelity / vibrant。
import {
  Hct,
  MaterialDynamicColors,
  SchemeContent,
  SchemeFidelity,
  SchemeTonalSpot,
  SchemeVibrant,
} from '@material/material-color-utilities';

const SEED = process.argv[2] ?? '#4C6FBF';
const VARIANT = (process.argv[3] ?? 'tonalSpot').toLowerCase();

const SCHEMES = {
  tonalspot: SchemeTonalSpot,
  content: SchemeContent,
  fidelity: SchemeFidelity,
  vibrant: SchemeVibrant,
};
const Scheme = SCHEMES[VARIANT.replace(/[-_]/g, '')];
if (!Scheme) throw new Error(`unknown variant: ${VARIANT}`);

const seedArgb = parseInt(SEED.replace('#', ''), 16) | 0xff000000;
const seedHct = Hct.fromInt(seedArgb);

// 与 Compose material3 的 lightColorScheme / darkColorScheme 形参一一对应。
const ROLES = [
  'primary', 'onPrimary', 'primaryContainer', 'onPrimaryContainer', 'inversePrimary',
  'secondary', 'onSecondary', 'secondaryContainer', 'onSecondaryContainer',
  'tertiary', 'onTertiary', 'tertiaryContainer', 'onTertiaryContainer',
  'background', 'onBackground',
  'surface', 'onSurface', 'surfaceVariant', 'onSurfaceVariant', 'surfaceTint',
  'inverseSurface', 'inverseOnSurface',
  'error', 'onError', 'errorContainer', 'onErrorContainer',
  'outline', 'outlineVariant', 'scrim',
  'surfaceBright', 'surfaceDim',
  'surfaceContainerLowest', 'surfaceContainerLow', 'surfaceContainer',
  'surfaceContainerHigh', 'surfaceContainerHighest',
  'primaryFixed', 'primaryFixedDim', 'onPrimaryFixed', 'onPrimaryFixedVariant',
  'secondaryFixed', 'secondaryFixedDim', 'onSecondaryFixed', 'onSecondaryFixedVariant',
  'tertiaryFixed', 'tertiaryFixedDim', 'onTertiaryFixed', 'onTertiaryFixedVariant',
];

const colors = new MaterialDynamicColors();
const hex = (argb) => '#' + (argb & 0xffffff).toString(16).toUpperCase().padStart(6, '0');

function roleArgb(scheme, role) {
  // 0.3.x 的角色是类的静态属性，0.4.x 改成了实例方法 —— 两种形态都兼容。
  const entry = MaterialDynamicColors[role] ?? colors[role];
  const dc = typeof entry === 'function' ? entry.call(colors) : entry;
  if (!dc) throw new Error(`no such role: ${role}`);
  return dc.getArgb(scheme);
}

function kotlin(name, scheme) {
  const lines = ROLES.map((role) => {
    const argb = roleArgb(scheme, role);
    return `    ${role} = Color(0x${(argb >>> 0).toString(16).toUpperCase().padStart(8, '0')}),`;
  });
  return `internal val ${name} = ${scheme.isDark ? 'dark' : 'light'}ColorScheme(\n${lines.join('\n')}\n)`;
}

const light = new Scheme(seedHct, false, 0);
const dark = new Scheme(seedHct, true, 0);

console.log(`// seed=${SEED} variant=${VARIANT} spec=2021`);
console.log(`// seed HCT: hue=${seedHct.hue.toFixed(1)} chroma=${seedHct.chroma.toFixed(1)} tone=${seedHct.tone.toFixed(1)}`);
console.log(kotlin('LightColors', light));
console.log('');
console.log(kotlin('DarkColors', dark));
console.log('');
// windowBackground 要同步写进 res/values/colors.xml 与 res/values-night/colors.xml。
console.log(`// windowBackground light=${hex(roleArgb(light, 'background'))} dark=${hex(roleArgb(dark, 'background'))}`);

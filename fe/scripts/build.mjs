import { cp, mkdir, readFile, rm, writeFile } from 'node:fs/promises';
import { randomUUID } from 'node:crypto';
import { parseArgs } from 'node:util';

const { values } = parseArgs({ options: { 'same-origin': { type: 'boolean' } } });

const source = new URL('../src/', import.meta.url);
const output = new URL('../dist/', import.meta.url);
const { version } = JSON.parse(await readFile(new URL('../package.json', import.meta.url), 'utf8'));

await rm(output, { recursive: true, force: true });
await cp(source, output, { recursive: true });

const shadowCache = new URL('cafe-shadow-cache.js', output);
const cacheSource = await readFile(shadowCache, 'utf8');
await writeFile(shadowCache, cacheSource.replace("const shadowBuild = '';", `const shadowBuild = '${randomUUID()}';`));

if (values['same-origin']) {
  await writeFile(new URL('api-origin.js', output), 'export const apiOrigin = null;\n');
}

const socialResult = new URL('./social-result.html', import.meta.url);
for (const provider of ['google', 'kakao']) {
  const directory = new URL(`auth/social/${provider}/`, output);
  await mkdir(directory, { recursive: true });
  await cp(socialResult, new URL('index.html', directory));
}

const index = new URL('index.html', output);
const html = await readFile(index, 'utf8');
await writeFile(index, html.replace(
  /(<strong id="(?:settings|entry)-service-version">)<\/strong>/g,
  `$1v${version}</strong>`
));

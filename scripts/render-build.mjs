// Custom no-Docker Render bootstrap. Node provisions tools; the application is Java.
// Run inside Render's Linux native environment. All downloaded archives are verified.
import { createHash } from 'node:crypto';
import { createReadStream } from 'node:fs';
import { mkdir, readFile, writeFile } from 'node:fs/promises';
import { spawn } from 'node:child_process';
import path from 'node:path';

if (process.platform !== 'linux' || !['x64', 'arm64'].includes(process.arch)) {
  throw new Error('Render build requires Linux x64 or arm64. For local builds use mvn -B verify.');
}
const root = process.cwd(), tools = path.join(root, '.render-tools');
await mkdir(tools, { recursive: true });
const run = (file, args, env = process.env) => new Promise((resolve, reject) => {
  const p = spawn(file, args, { cwd: root, env, stdio: 'inherit' });
  p.on('error', reject); p.on('exit', code => code === 0 ? resolve() : reject(new Error(`${file} failed (${code})`)));
});
async function fetchFile(url, output) {
  if (new URL(url).protocol !== 'https:') throw new Error('HTTPS required for tools');
  await run('curl', ['--fail', '--location', '--silent', '--show-error', '--retry', '3', '--connect-timeout', '20', '--max-time', '600', '--proto', '=https', '--proto-redir', '=https', '--output', output, url]);
}
async function checksum(file, algorithm) {
  const hash = createHash(algorithm);
  for await (const chunk of createReadStream(file)) hash.update(chunk);
  return hash.digest('hex');
}
const arch = process.arch === 'arm64' ? 'aarch64' : 'x64';
const javaVersion = '17.0.21+9', mavenVersion = '3.9.11';
const metadataFile = path.join(tools, 'jdk-metadata.json');
await fetchFile(`https://api.adoptium.net/v3/assets/version/${encodeURIComponent(javaVersion)}?architecture=${arch}&heap_size=normal&image_type=jdk&jvm_impl=hotspot&os=linux&vendor=eclipse`, metadataFile);
const releases = JSON.parse(await readFile(metadataFile, 'utf8'));
const release = releases[0], binary = release?.binaries?.find(b => b.architecture === arch && b.os === 'linux' && b.image_type === 'jdk');
const pkg = binary?.package;
if (!pkg || !/^[a-f0-9]{64}$/i.test(pkg.checksum) || !pkg.link.startsWith('https://github.com/adoptium/temurin17-binaries/releases/download/')) throw new Error('Unexpected Temurin metadata');
const javaArchive = path.join(tools, 'jdk.tar.gz');
await fetchFile(pkg.link, javaArchive);
if (await checksum(javaArchive, 'sha256') !== pkg.checksum.toLowerCase()) throw new Error('Java checksum mismatch');
const jdk = path.join(tools, 'jdk'); await mkdir(jdk, { recursive: true });
await run('tar', ['-xzf', javaArchive, '-C', jdk, '--strip-components=1']);
const mavenBase = `https://repo.maven.apache.org/maven2/org/apache/maven/apache-maven/${mavenVersion}/apache-maven-${mavenVersion}-bin.tar.gz`;
const mavenArchive = path.join(tools, 'maven.tar.gz'), checksumFile = path.join(tools, 'maven.sha512');
await fetchFile(mavenBase, mavenArchive); await fetchFile(`${mavenBase}.sha512`, checksumFile);
const expected = (await readFile(checksumFile, 'utf8')).trim().split(/\s/)[0].toLowerCase();
if (!/^[a-f0-9]{128}$/.test(expected) || await checksum(mavenArchive, 'sha512') !== expected) throw new Error('Maven checksum mismatch');
const maven = path.join(tools, 'maven'); await mkdir(maven, { recursive: true });
await run('tar', ['-xzf', mavenArchive, '-C', maven, '--strip-components=1']);
const env = { ...process.env, JAVA_HOME: jdk, PATH: `${jdk}/bin:${process.env.PATH}`, MAVEN_OPTS: '-Xmx512m' };
await run(`${jdk}/bin/java`, ['-version'], env);
await run(`${maven}/bin/mvn`, ['-B', 'verify'], env);
await writeFile(path.join(tools, 'tool-versions.json'), JSON.stringify({ java: javaVersion, maven: mavenVersion, javaSha256: pkg.checksum, mavenSha512: expected }, null, 2));
console.log('Render build complete. Start with: bash scripts/render-start.sh');

// Send public Maven coordinates only to OSV. No source, game data, credentials or player data.
// First run: mvn -B dependency:tree -DoutputFile=verification/browser/dependencies.txt
import { readFile, writeFile, mkdir } from 'node:fs/promises';
import path from 'node:path';
const input = process.argv[2] || 'verification/browser/dependencies.txt';
const output = process.argv[3] || 'verification/browser/dependency-audit.json';
const text = await readFile(input, 'utf8');
const packages = new Map();
for (const line of text.split(/\r?\n/)) {
  const m = line.match(/([\w.-]+):([\w.-]+):jar:(?:([\w.-]+):)?([\w.+-]+):(compile|runtime|test|provided)/);
  if (m) packages.set(`${m[1]}:${m[2]}:${m[4]}`, { name: `${m[1]}:${m[2]}`, version: m[4], scope: m[5] });
}
if (!packages.size) throw new Error('No Maven coordinates found. Generate the dependency tree first.');
const list = [...packages.values()];
const response = await fetch('https://api.osv.dev/v1/querybatch', {
  method: 'POST', headers: { 'Content-Type': 'application/json' },
  body: JSON.stringify({ queries: list.map(p => ({ package: { ecosystem: 'Maven', name: p.name }, version: p.version })) }),
  signal: AbortSignal.timeout(30000)
});
if (!response.ok) throw new Error(`OSV returned ${response.status}; audit is NOT VERIFIED.`);
const result = await response.json();
const findings = list.map((p, i) => ({ ...p, vulnerabilities: result.results[i].vulns || [] }));
const report = { checkedAt: new Date().toISOString(), source: 'https://osv.dev', packages: findings, status: findings.some(p => p.vulnerabilities.length) ? 'FINDINGS' : 'NO_KNOWN_VULNERABILITIES_RETURNED' };
await mkdir(path.dirname(output), { recursive: true }); await writeFile(output, JSON.stringify(report, null, 2));
console.log(`${report.status}: ${findings.length} Maven coordinates queried.`);
for (const p of findings.filter(p => p.vulnerabilities.length)) console.log(`${p.name}:${p.version}: ${p.vulnerabilities.map(v => v.id).join(', ')}`);
if (report.status === 'FINDINGS') process.exitCode = 1;

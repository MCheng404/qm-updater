import { describe, expect, it } from 'vitest';
import {
  DEFAULT_REPO,
  buildInstallGuide,
  buildReleaseNotes,
  releaseAssetUrl,
} from '../release-notes.mjs';

const TAG = 'v2.5.4';
const VERSION = '2.5.4';
const BASE = `https://github.com/${DEFAULT_REPO}/releases/download/${TAG}`;

describe('release-notes install guide', () => {
  it('links every formal release asset directly in the install table', () => {
    const guide = buildInstallGuide({ tag: TAG, version: VERSION });

    const expectedFiles = [
      'qm-updater-2.5.4-x64-setup.exe',
      'qm-updater-x64.exe',
      'qm-updater-2.5.4-arm64-setup.exe',
      'qm-updater-arm64.exe',
      'qm-updater-2.5.4-arm64-v8a.apk',
      'qm-updater-2.5.4-armeabi-v7a.apk',
      'qm-updater-2.5.4-x86_64.apk',
      'qm-updater-2.5.4-x86.apk',
      'qm-updater-2.5.4-universal.apk',
      'SHA256SUMS.txt',
    ];
    for (const file of expectedFiles) {
      expect(guide).toContain(`[${file}](${BASE}/${file})`);
    }
    expect(guide).toContain('## 设备安装指导');
    expect(guide).toContain('**安装提示**');
  });

  it('matches the actual test-build assets instead of linking missing installers', () => {
    const tag = 'v2.5.4-build.12';
    const version = '2.5.4-build.12';
    const guide = buildInstallGuide({ tag, version, variant: 'test' });

    expect(guide).toContain(
      `[qm-updater-${version}-x64.exe](https://github.com/${DEFAULT_REPO}/releases/download/${tag}/qm-updater-${version}-x64.exe)`,
    );
    for (const abi of ['arm64-v8a', 'armeabi-v7a', 'x86_64', 'x86', 'universal']) {
      expect(guide).toContain(`qm-updater-${version}-${abi}.apk`);
    }
    expect(guide).not.toContain('x64-setup.exe');
    expect(guide).not.toContain('arm64-setup.exe');
    expect(guide).not.toContain('qm-updater-arm64.exe');
  });

  it('prepends changelog and variant header before the install guide', () => {
    const notes = buildReleaseNotes({
      tag: TAG,
      version: VERSION,
      changes: '- feat: add developer mode (abc1234)',
    });

    expect(notes.startsWith("## What's Changed\n\n- feat: add developer mode (abc1234)\n\n## 设备安装指导"))
      .toBe(true);
    expect(notes.endsWith('\n')).toBe(true);

    const testNotes = buildReleaseNotes({
      tag: 'v2.5.4-build.3',
      version: '2.5.4-build.3',
      variant: 'test',
      changes: '- fix: test build',
    });
    expect(testNotes.startsWith('## Test build\n\n> 自动测试版')).toBe(true);
    expect(testNotes).toContain('## 设备安装指导（测试版）');
  });

  it('rejects mismatched tag/version and unsupported variants', () => {
    expect(() => buildInstallGuide({ tag: 'v2.5.4', version: '2.5.3' })).toThrow(/不一致/);
    expect(() => buildInstallGuide({ tag: '2.5.4', version: VERSION })).toThrow(/v 开头/);
    expect(() => buildInstallGuide({ tag: TAG, version: VERSION, variant: 'nightly' })).toThrow(
      /variant/,
    );
  });

  it('builds release asset URLs with url-safe path segments', () => {
    expect(releaseAssetUrl('owner/repo', 'v1.0.0', 'a b.apk')).toBe(
      'https://github.com/owner/repo/releases/download/v1.0.0/a%20b.apk',
    );
  });
});
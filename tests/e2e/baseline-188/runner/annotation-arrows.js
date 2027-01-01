import { expect } from '@playwright/test';
import { writeFileSync } from 'node:fs';
import { join } from 'node:path';
import { pathToFileURL } from 'node:url';
import { out, task, signIn, claim } from './annotation-helpers.js';

// 复核两个 S 箭头到主结论外框的距离。仅检查 marker-end 存在会漏掉被节点遮挡的箭头。
async function measure(page, id) {
  const tips = page.locator('.diagram-svg .diagram-edges line[marker-end]');
  await expect(tips).toHaveCount(2);
  const geometry = await tips.evaluateAll((lines) =>
    lines.map((line) => {
      const root = line.ownerSVGElement;
      const marker = root.querySelector('marker#xl-arrow');
      const target = root.querySelector('.prop-node--role-conclusion .conclusion-halo').getBBox();
      const x = line.x2.baseVal.value;
      const y = line.y2.baseVal.value;
      const clearance = Math.max(target.x - x, x - target.x - target.width, target.y - y, y - target.y - target.height);
      return {
        end: [x, y],
        target: [target.x, target.y, target.width, target.height],
        clearance,
        markerVisible: getComputedStyle(line).markerEnd.includes('#xl-arrow') &&
          getComputedStyle(marker.querySelector('path')).fill !== 'none',
      };
    }),
  );
  return { id, geometry };
}

export async function checkArrows(browser, baseURL) {
  const p = await signIn(browser, baseURL, 'annotator');
  const data = await claim(p);
  expect(data.relations).toHaveLength(2);
  const standalone = await p.context().newPage();
  await standalone.goto(pathToFileURL(join(out, 'B-083.svg')).href);
  const results = [await measure(p, 'B-101'), await measure(standalone, 'B-083')];
  const record = { checkedAt: new Date().toISOString(), task, docId: data.docId, edge: browser.version(), results };
  writeFileSync(join(out, 'arrow-check.json'), JSON.stringify(record, null, 2) + '\n');
  await p.context().close();
  for (const {id, geometry} of results) {
    for (const tip of geometry) {
      expect.soft(tip.markerVisible, id).toBe(true);
      expect.soft(tip.clearance, id + ' 箭头须位于外框之外').toBeGreaterThan(1);
      expect.soft(tip.clearance, id + ' 箭头应靠近目标').toBeLessThan(10);
    }
  }
}

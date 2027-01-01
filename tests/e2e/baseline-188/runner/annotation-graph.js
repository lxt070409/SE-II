import { expect } from '@playwright/test';
import { createHash } from 'node:crypto';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { pathToFileURL } from 'node:url';
import { add, click, mark, out, removeLast, reload } from './annotation-helpers.js';

async function verifyGraph(p) {
  await expect(p.locator('.prop-node')).toHaveCount(3);
  await expect(p.locator('.rel-node')).toHaveCount(2);
  await expect(p.locator('.diagram-edges line')).toHaveCount(4);
  const info = await p.locator('.diagram-svg').evaluate((svg) => {
    const props = [1, 2, 3].map((i) =>
      [...svg.querySelectorAll('.prop-node')].find((node) => node.textContent.includes('P' + i)),
    );
    const centers = props.map((node) => {
      const box = node.querySelector('.prop-box').getBBox();
      return [box.x + box.width / 2, box.y + box.height / 2];
    });
    const edges = [...svg.querySelectorAll('.diagram-edges line')];
    return {
      readable: props.every((node) => {
        const t = node.querySelector('text');
        return (
          getComputedStyle(t).fill !== 'none' &&
          t.getBBox().width > 0 &&
          getComputedStyle(t).fill !== getComputedStyle(node.querySelector('.prop-box')).fill
        );
      }),
      visible: edges.every((e) => getComputedStyle(e).stroke !== 'none' && +getComputedStyle(e).opacity > 0),
      arrows: edges
        .filter((e) => e.hasAttribute('marker-end'))
        .map((e) => [+e.getAttribute('x2'), +e.getAttribute('y2')]),
      starts: edges
        .filter((e) => !e.hasAttribute('marker-end'))
        .map((e) => [+e.getAttribute('x1'), +e.getAttribute('y1')]),
      centers,
      marker: svg.querySelectorAll('marker path').length,
    };
  });
  expect(info.marker).toBeGreaterThan(0);
  // 箭头应指向 P3，不把线段精确终止在节点中心作为通过条件。
  function nearest([x, y]) {
    const distances = info.centers.map(([cx, cy]) => Math.hypot(x - cx, y - cy));
    return distances.indexOf(Math.min(...distances)) + 1;
  }
  expect(info.arrows.map(nearest)).toEqual([3, 3]);
  expect(info.starts.map(nearest).sort()).toEqual([1, 2]);
  expect(info.readable && info.visible).toBe(true);
}
export async function graph(p) {
  await verifyGraph(p);
  await mark(p, 80, '三个命题节点、两个关系节点、四段连线');
  const stage = p.locator('.diagram-stage');
  const wrap = p.locator('.diagram-canvas-wrap');
  await click(p, '放大图示');
  await expect(p.locator('.zoom-readout')).not.toHaveText('100%');
  await wrap.scrollIntoViewIfNeeded();
  const before = await stage.getAttribute('style');
  const box = await wrap.boundingBox();
  await p.mouse.move(box.x + 9, box.y + 9);
  await p.mouse.down();
  await p.mouse.move(box.x + 51, box.y + 37, { steps: 8 });
  await p.mouse.up();
  await expect(stage).not.toHaveAttribute('style', before);
  await mark(p, 81, '放大后拖拽改变视图变换，复位前保留缩放');
  await click(p, '复位');
  await expect(p.locator('.zoom-readout')).toHaveText('100%');
  await click(p, '列表视图');
  await expect(p.locator('.fallback-item')).toHaveCount(5);
  for (const id of ['P1', 'P2', 'P3', 'R1', 'R2'])
    await expect(p.locator('.diagram-fallback-list')).toContainText(id);
  await mark(p, 82, '列表保留 P1～P3、R1～R2');
  await click(p, '切换图示');
  await verifyGraph(p);
  await mark(p, 101, '切回图示，文字与底色不同，P1、P2 指向 P3，箭头标记存在');
  const [dl] = await Promise.all([p.waitForEvent('download'), click(p, '导出 SVG')]);
  const file = join(out, 'B-083.svg');
  await dl.saveAs(file);
  const svg = await p.context().newPage();
  await svg.goto(pathToFileURL(file).href);
  await verifyGraph(svg);
  await mark(
    svg,
    83,
    '独立打开 SVG，文字与连线数据可读，箭头可见性另测，SHA-256 ' +
      createHash('sha256').update(readFileSync(file)).digest('hex'),
  );
  await svg.close();
  await removeLast(p);
  await expect(p.locator('.rel-item')).toHaveCount(1);
  await expect(p.locator('.rel-node')).toHaveCount(1);
  await expect(p.locator('.diagram-edges line')).toHaveCount(2);
  await mark(p, 84, '移除第二条关系后图和列表只剩一条');
  await add(p, 'S', 2, 3);
  expect((await reload(p)).relations).toHaveLength(2);
  await verifyGraph(p);
}

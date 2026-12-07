// 校验 MapLibreView.kt 里拼出来的 style JSON 是否合法，并抽验瓦片 URL 可访问
import https from 'node:https';

const key = process.argv[2] || '';

function tiles(layer) {
  return Array.from({ length: 8 }, (_, i) =>
    `"https://t${i}.tianditu.gov.cn/${layer}_w/wmts` +
    `?SERVICE=WMTS&REQUEST=GetTile&VERSION=1.0.0` +
    `&LAYER=${layer}&STYLE=default&TILEMATRIXSET=w&FORMAT=tiles` +
    `&TILEMATRIX={z}&TILEROW={y}&TILECOL={x}&tk=${key}"`
  ).join(',');
}

const json = `{
  "version": 8,
  "sources": {
    "tdt-vec": { "type": "raster", "tiles": [${tiles('vec')}], "tileSize": 256, "minzoom": 3, "maxzoom": 18 },
    "tdt-cva": { "type": "raster", "tiles": [${tiles('cva')}], "tileSize": 256, "minzoom": 3, "maxzoom": 18 },
    "pick": { "type": "geojson", "data": { "type": "FeatureCollection", "features": [] } }
  },
  "layers": [
    { "id": "bg", "type": "background", "paint": { "background-color": "#E9EEF3" } },
    { "id": "vec", "type": "raster", "source": "tdt-vec" },
    { "id": "cva", "type": "raster", "source": "tdt-cva" },
    { "id": "pick", "type": "circle", "source": "pick",
      "paint": { "circle-radius": 8, "circle-color": "#1F6FEB",
                 "circle-stroke-width": 3, "circle-stroke-color": "#FFFFFF" } }
  ]
}`;

let style;
try {
  style = JSON.parse(json);
  console.log('JSON 合法 ✓');
} catch (e) {
  console.error('JSON 非法 ✗', e.message);
  process.exit(1);
}

const vec = style.sources['tdt-vec'].tiles;
console.log('矢量瓦片地址数:', vec.length, '(应为 8)');

// 取一个真实瓦片地址，把占位符换成 z=3,y=3,x=6 实测
const sample = vec[0]
  .replace('{z}', '3').replace('{y}', '3').replace('{x}', '6');

https.get(sample, { headers: { 'User-Agent': 'Mozilla/5.0 (Linux; Android 14)' } }, (res) => {
  console.log('抽样瓦片请求:', res.statusCode, res.headers['content-type']);
  res.resume();
  res.on('end', () => {
    const ok = res.statusCode === 200 && /image/.test(res.headers['content-type'] || '');
    console.log(ok ? '瓦片链路 ✓' : '瓦片链路 ✗');
    process.exit(ok ? 0 : 1);
  });
}).on('error', (e) => {
  console.error('请求失败', e.message);
  process.exit(1);
});

// Turns the bundled task icons into Android drawables for the widgets. Run from the project folder: node tools/widget-icons.mjs
import fs from 'node:fs';
const window = {};
new Function('window', fs.readFileSync('app/src/main/assets/icons.js', 'utf8'))(window);
const save = (name, d) => fs.writeFileSync(`app/src/main/res/drawable/w_${name.replace(/-/g, '_')}.xml`, `<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="24dp" android:height="24dp" android:viewportWidth="256" android:viewportHeight="256">\n    <path android:fillColor="#FFFFFF" android:pathData="${d}" />\n</vector>\n`);
for (const n of window.HABIT_ICONS) save(n, window.ICONS['h:' + n]);
save('check', window.ICONS.check);
save('play', window.ICONS['f:play']);

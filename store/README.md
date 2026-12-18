# Tyboard store

`index.json` is the public catalogue the app's **Theme & layout store** downloads. Packs are plain JSON data (no code).

## Theme pack
```json
{"id":"my-theme","name":"My theme","type":"theme","author":"You","description":"…","dark":true,
 "colors":{"background":"#0B0F1A","key":"#151B2E","text":"#E8F0FF","accent":"#00E5FF"},
 "keyStyle":"raised|flat|outlined","corner":10,"border":false,"font":"sans|medium|condensed|serif|mono|casual",
 "opacity":100,"image":"https://example.com/optional-background.jpg"}
```

## Layout pack
Three rows of letters (row 1: 5–10, row 2: 5–10, row 3: 3–9), optional long-press `popups`, optional `dictionary` of `en`, `es` or `de` for suggestions.

## Adding yours
Open a pull request adding an entry to `index.json`. Or host your own index anywhere over https and paste the address in *Settings → Appearance → Theme store address*.

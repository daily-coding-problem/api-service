# Banner source

`brand/banner.png` and `brand/banner.gif` are drawn from the API's own answers. To draw them again, from the repository root:

```sh
npm ci --prefix brand/source
flox activate -- bash brand/source/build.sh
```

This needs Node.js and `ffmpeg` besides the Flox environment. It builds the API, starts it on `127.0.0.1` against a throwaway PostgreSQL holding the sample rows in `seed.sql`, asks it for each menu item and draws what comes back. It stops if any request fails.

The problem texts in `seed.sql` are written for this banner. The random state shows whichever problem the API picked, so a rebuild can differ.

`brand/logo.svg` is drawn by hand. The banner colors are paper `FFCDB8`, ink `17121F` and violet `5145DD`. README badges use label `17121F` with value and logo `FFCDB8`.

The Libre Franklin font is under the SIL Open Font License, in `LibreFranklin-OFL.txt`.

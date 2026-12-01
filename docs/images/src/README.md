# Sources for the README pictures

The pictures in `docs/images/` are drawings of the app's own screens, made from the sizes, words and
glyphs in the Android code. They are not photos of a phone. To redraw them (after a change to the
app's name or wording), edit the text in these files to match the app, then run, with Node.js and
Playwright installed:

    node render.js ../

# Manual test project for WEB-INF/zk.xml on ZK 11

A minimal ZK `11.0.0-Beta` web app whose `WEB-INF/zk.xml` links `/css/brand.css` through
`<theme-uri>`. The stylesheet overrides the Marble colour tokens (`--zk-color-primary` and its
companions), so buttons, radios and other primary-coloured parts turn purple instead of Marble's
default blue. ZK 11 ships only the Marble theme, so a preferred theme shows no difference here;
restyling Marble through `theme-uri` is how a ZK 11 project customises its look.

It is the demo project for Marketplace screenshot 11 (`src/main/webapp/marketplace/11-zkxml-theme.zul`).
The ZK 10 checks of the preferred theme, `theme-uri` and `embed` stay in `manual-test-zkxml/`.

Open `src/main/webapp/marketplace/11-zkxml-theme.zul` in the Layout Preview: the buttons and the
checked radio are purple. Move `WEB-INF/zk.xml` away and they turn blue.

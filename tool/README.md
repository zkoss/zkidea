# Tools

- `custom-attributes/generate_catalog.py` — regenerates `zkidea/src/main/resources/org/zkoss/zkidea/completion/custom-attributes.json` (the `<custom-attributes>` completion list, issue #65) from a local zkdoc checkout: `python3 tool/custom-attributes/generate_catalog.py <zkdoc> > zkidea/src/main/resources/org/zkoss/zkidea/completion/custom-attributes.json`. Run it after the Configuration Reference changes and commit the script and the JSON together; the build never needs zkdoc.

# specimen.json value-node schema

Moved out of SKILL.md. Read it before writing `specimen.json`: it holds a full worked instance and why every level must match the real class.

The value-node schema, fixed by `document.py` and `build_items`:

```json
{
  "root": "com.example.harvest.model.HarvestReport",
  "instance": {
    "kind": "object",
    "type": "com.example.harvest.model.HarvestReport",
    "fields": {
      "tables": {
        "kind": "list",
        "element": "com.example.harvest.model.HarvestReport$Table",
        "items": [
          {
            "kind": "object",
            "type": "com.example.harvest.model.HarvestReport$Table",
            "fields": {
              "groupingFamilyId": { "kind": "scalar", "value": "7", "provenance": "captured" },
              "frostLosses": {
                "kind": "list",
                "element": "com.example.harvest.model.HarvestReport$CropFrostLoss",
                "items": [
                  {
                    "kind": "object",
                    "type": "com.example.harvest.model.HarvestReport$CropFrostLoss",
                    "fields": {
                      "crop": { "kind": "scalar", "value": "302", "provenance": "captured" },
                      "thisYear": {
                        "kind": "object",
                        "type": "com.example.harvest.service.FrostLoss",
                        "fields": {
                          "totalLoss": { "kind": "scalar", "value": "0.0412", "provenance": "chosen" }
                        }
                      },
                      "nextYear": { "kind": "null" }
                    }
                  }
                ]
              }
            }
          }
        ]
      },
      "totalNextYear": { "kind": "null" }
    }
  }
}
```

Every level in a specimen must be a level the real class actually has, checked
against `extract_types` output: in the example, `tables` is a `List<Table>`,
`Table.frostLosses` a `List<CropFrostLoss>`, and
`CropFrostLoss.thisYear` is declared `FrostLoss` — an object with
its own fields, not a number. Skipping a level, or giving an object field a scalar,
puts values under `(type, field)` pairs that do not exist and the rows they belong to
stay empty.

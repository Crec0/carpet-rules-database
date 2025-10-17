# Schema
```toml
# can be parser-legacy, parser-json, parser-yaml
[[parser-version]]
name = "Display Name"
# By default, parser automatically parses files ending with the keyword "settings" (case-insensitive)
# However, if you have additional files or differently named file, please add it here
rules-file-overrides = [ "path/to/rules/file" ]
# By default, parser automatically parses files ending with the keyword "rule" (case-insensitive)
# However, if you have a differently named annotation or please add it here
rules-annotation-overrides = [ "MyCustomCarpetRuleAnnotation" ]
# source can be either "modrinth" or "curseforge"
source = "modrinth"
# project id from curseforge OR permanent project id from modrinth
project-id = "jE0SjGuf"
# Path to the language file
# Supports json or yaml
# src/main/resources/assets/path/to/lang/en_us.yml
#                           ^^^^^^^^^^^^^^^^^^^^^^
lang-file-path = "path/to/lang/en_us.yml" 
# Root where carpet rules are contained.
# Ideally can be skipped if it's in root. However, if any level of nesting, please mention the path here!
rules-root = "name.some-subroot.some-root.root" 
```

// several licenseMerges entries may share the main license, unlike entries that repeat it (ISSUE-159)
assert new File(basedir, 'target/generated-sources/license/THIRD-PARTY.txt').isFile()
assert !new File(basedir, 'build.log').text.contains('was already registered in the configuration')

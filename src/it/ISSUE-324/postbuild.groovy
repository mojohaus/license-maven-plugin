def lines = new File(basedir, 'target/generated-sources/license/THIRD-PARTY.txt').readLines()
def hbase = lines.findAll { it.contains('org.apache.hbase:hbase-annotations:') }
assert hbase.size() == 1 : hbase
assert hbase[0].contains('org.apache.hbase:hbase-annotations:2.1.3 ')

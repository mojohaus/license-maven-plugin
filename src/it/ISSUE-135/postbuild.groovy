def file = new File(basedir, 'target/generated-sources/org/example/test/InvalidLicenseHeader.java')
def content = file.text
assert content.contains('GNU Lesser General Public License')
// the import that shared the package line must survive the new header
assert content.contains('import java.io.File;')

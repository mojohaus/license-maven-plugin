def log = new File(basedir, 'build.log').text
assert log.contains('The license Apache 2 was already registered in the configuration')

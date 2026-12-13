def log = new File(basedir, 'build.log').text
assert log.contains('The license The Apache Software License, Version 2.0 was already registered in the configuration')

['target/site/third-party-report.html', 'target/site/aggregate-third-party-report.html',
        'child-1/target/site/third-party-report.html'].each { path ->
    assert new File(basedir, path).isFile() : path
}
true

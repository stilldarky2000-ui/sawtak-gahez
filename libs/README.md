# libs
Binary jars are not committed. Download jump3r 1.0.5 from Maven Central
(de.sciss:jump3r, sha1 ec304aa75fbe67421c79a171052bec4db3ae5b7b, LGPL 2.1),
save as jump3r-1.0.5.jar, then create jump3r-core.jar by removing the
de/sciss/jump3r/lowlevel package from it (depends on javax.sound, absent
on Android). See NOTICE.txt.

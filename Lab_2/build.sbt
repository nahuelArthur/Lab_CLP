version := "1.7"
organization := "ch.epfl.lara"
scalaVersion := "3.7.2"
assembly / test := {}
name := "amyc"

Compile / scalaSource := baseDirectory.value / "src"
scalacOptions ++= Seq("-feature")

Test / scalaSource := baseDirectory.value / "test" / "scala"
Test / parallelExecution := false
libraryDependencies += "com.novocode" % "junit-interface" % "0.11" % "test"
libraryDependencies += "org.apache.commons" % "commons-lang3" % "3.4" % "test"

// Dependancies pour svl je crois
libraryDependencies ++= Seq(
  "org.eclipse.lsp4j" % "org.eclipse.lsp4j"       % "0.23.1",
  "org.eclipse.lsp4j" % "org.eclipse.lsp4j.jsonrpc" % "0.23.1",
  "org.eclipse.lsp4j" % "org.eclipse.lsp4j" % "0.21.0"
)
// Jsp ce que c'est ça, à mettre peut être
//libraryDependencies += "com.github.epfl-lara" %% "silex" % "0.5"
testOptions += Tests.Argument(TestFrameworks.JUnit, "-v")


assembly / assemblyMergeStrategy  :=
  {
    {
      case PathList("META-INF", xs @ _*) => MergeStrategy.discard
      case _ => MergeStrategy.first
    }
  }

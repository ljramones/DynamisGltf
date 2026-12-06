"""Build the DynamisGltf Maven bundle from a committed source tree."""
import argparse
import hashlib
import subprocess
import tarfile
from datetime import datetime
from pathlib import Path
from tempfile import TemporaryDirectory
from xml.etree import ElementTree
from zipfile import ZIP_DEFLATED, ZipFile, ZipInfo


def build(commit, output):
    root = Path(__file__).resolve().parents[1]
    with TemporaryDirectory(prefix="dynamis-gltf-release-") as temporary:
        source = Path(temporary)
        with subprocess.Popen(["git", "archive", commit], cwd=root, stdout=subprocess.PIPE) as proc:
            with tarfile.open(fileobj=proc.stdout, mode="r|") as archive:
                archive.extractall(source, filter="data")
            if proc.wait():
                raise RuntimeError("git archive failed")

        pom = source / "pom.xml"
        model = ElementTree.parse(pom).getroot()
        artifact = model.findtext("{*}artifactId")
        development = model.findtext("{*}version")
        version = development.removesuffix("-SNAPSHOT")
        stamp = datetime.fromisoformat(model.findtext("{*}properties/{*}project.build.outputTimestamp"))
        pom.write_text(pom.read_text().replace(f"<version>{development}</version>", f"<version>{version}</version>", 1))
        subprocess.run(["mvn", "-B", "-ntp", "-DskipTests", "-Dnotimestamp=true", "clean", "package",
                        "org.apache.maven.plugins:maven-source-plugin:3.3.1:jar-no-fork",
                        "org.apache.maven.plugins:maven-javadoc-plugin:3.12.0:jar"], cwd=source, check=True)

        stem = f"{artifact}-{version}"
        location = f"repository/org/dynamisengine/{artifact}/{version}/{stem}"
        files = {location + ".pom": pom.read_bytes()}
        for suffix in (".jar", "-sources.jar", "-javadoc.jar"):
            files[location + suffix] = (source / "target" / (stem + suffix)).read_bytes()
        installer = f'''#!/bin/sh
set -eu
cd "$(dirname "$0")"
base="{location}"
exec mvn -N -B -ntp org.apache.maven.plugins:maven-install-plugin:3.2.0:install-file \\
    "-Dfile=$base.jar" "-DpomFile=$base.pom" "-Dsources=$base-sources.jar" "-Djavadoc=$base-javadoc.jar" "$@"
'''
        files["install.sh"] = installer.encode()
        for name in ("LICENSE", "NOTICE"):
            files[name] = (source / name).read_bytes()
        output.mkdir(parents=True, exist_ok=True)
        bundle = output / (stem + "-maven.zip")
        with ZipFile(bundle, "w") as archive:
            for name, data in sorted(files.items()):
                info = ZipInfo(f"{stem}/{name}", stamp.timetuple()[:6])
                info.create_system = 3
                info.external_attr = (0o100755 if name == "install.sh" else 0o100644) << 16
                archive.writestr(info, data, compress_type=ZIP_DEFLATED, compresslevel=9)
        checksum = f"{hashlib.sha256(bundle.read_bytes()).hexdigest()}  {bundle.name}\n"
        (output / "SHA256SUMS").write_text(checksum, encoding="ascii")
        print(checksum, end="")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("commit")
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    build(args.commit, args.output)


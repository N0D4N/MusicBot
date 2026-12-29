{
  description = "JMusicBot - Discord music bot";

  inputs = {
    nixpkgs.url = "github:NixOS/nixpkgs/nixos-unstable";
  };

  outputs =
    { self, nixpkgs }:
    let
      javaVersion = "27";
      systems = [
        "x86_64-linux"
        "aarch64-linux"
      ];
      forAllSystems = nixpkgs.lib.genAttrs systems;
    in
    {
      packages = forAllSystems (
        system:
        let
          pkgs = nixpkgs.legacyPackages.${system};
          jdk = pkgs."temurin-bin-${javaVersion}";
          jre = pkgs."temurin-jre-bin-${javaVersion}";
          maven = pkgs.maven.override { jdk_headless = jdk; };

          jmusicbot = maven.buildMavenPackage {
            pname = "jmusicbot";
            version = "0-unstable-${self.shortRev or "dirty"}";

            src = pkgs.lib.fileset.toSource {
              root = ./.;
              fileset = pkgs.lib.fileset.unions [
                ./pom.xml
                ./src
              ];
            };

            mvnJdk = jdk;
            mvnHash = "sha256-WcVJQio4ClMnYsV3t30TjssBrTOuBpoBKYAmquhay7Q=";
            mvnParameters = "-P '!windows-natives'";

            installPhase = ''
              runHook preInstall

              mkdir -p $out/share/jmusicbot $out/bin
              cp target/JMusicBot-Snapshot-All.jar $out/share/jmusicbot/jmusicbot.jar

              cat > $out/bin/jmusicbot <<'EOF'
              #!@runtimeShell@
              set -euo pipefail
              export MALLOC_ARENA_MAX="''${MALLOC_ARENA_MAX:-2}"
              export GIT_COMMIT="''${GIT_COMMIT:-@gitCommit@}"
              export LD_LIBRARY_PATH="@libraryPath@''${LD_LIBRARY_PATH:+:$LD_LIBRARY_PATH}"
              extra_args=()
              if [ -n "''${JMUSICBOT_CONFIG:-}" ]; then
                extra_args+=("-Dconfig=$JMUSICBOT_CONFIG")
              fi
              exec @jre@/bin/java \
                -XX:+UseSerialGC \
                "-Xmx''${JMUSICBOT_MAX_HEAP:-500m}" \
                --enable-native-access=ALL-UNNAMED \
                "''${extra_args[@]}" \
                -jar "@out@/share/jmusicbot/jmusicbot.jar" \
                "$@"
              EOF
              substituteInPlace $out/bin/jmusicbot \
                --replace-fail "@runtimeShell@" "${pkgs.runtimeShell}" \
                --replace-fail "@jre@" "${jre}" \
                --replace-fail "@out@" "$out" \
                --replace-fail "@gitCommit@" "${self.shortRev or "unknown"}" \
                --replace-fail "@libraryPath@" "${pkgs.lib.makeLibraryPath [ pkgs.stdenv.cc.cc.lib ]}"
              chmod +x $out/bin/jmusicbot

              runHook postInstall
            '';

            meta = with pkgs.lib; {
              description = "A Discord music bot that's easy to set up and run yourself";
              homepage = "https://github.com/N0D4N/MusicBot";
              license = licenses.asl20;
              mainProgram = "jmusicbot";
              platforms = platforms.linux;
            };
          };
        in
        {
          inherit jmusicbot;
          default = jmusicbot;
        }
      );

      devShells = forAllSystems (
        system:
        let
          pkgs = nixpkgs.legacyPackages.${system};
          jdk = pkgs."temurin-bin-${javaVersion}";
          maven = pkgs.maven.override { jdk_headless = jdk; };
        in
        {
          default = pkgs.mkShell {
            packages = [
              jdk
              maven
            ];
            JAVA_HOME = "${jdk}";
          };
        }
      );
    };
}

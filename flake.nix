{
  description = "ItszuLib dev shell for NixOS: run the dev client without extra setup";

  inputs.nixpkgs.url = "github:NixOS/nixpkgs/nixos-unstable";

  outputs = { self, nixpkgs }:
    let
      system = "x86_64-linux";
      pkgs = nixpkgs.legacyPackages.${system};

      # Native libraries Minecraft's LWJGL natives dlopen at runtime (the set Prism Launcher uses). NixOS keeps the GPU
      # drivers in /run/opengl-driver/lib and puts no GL dispatcher on the loader path, so without these `runClient`
      # fails with "GLX: Failed to load GLX". LWJGL bundles its own GLFW, so nixpkgs' glfw is left out.
      libs = with pkgs; [
        libglvnd
        libGL
        openal
        alsa-lib
        libpulseaudio
        pipewire
        udev
        vulkan-loader
        libx11
        libxext
        libxcursor
        libxrandr
        libxxf86vm
        libxi
        wayland
        libxkbcommon
        flite # narrator
      ];
    in {
      devShells.${system}.default = pkgs.mkShell {
        packages = [
          # Starts gradlew and compiles the mod.
          pkgs.jdk25
        ];

        JAVA_HOME = "${pkgs.jdk25}";
        # The JDK toolchains the build uses (21 is for NeoForge's tooling), found by Gradle through
        # org.gradle.java.installations.fromEnv in gradle.properties.
        JDK_25 = "${pkgs.jdk25}";
        JDK_21 = "${pkgs.jdk21}";

        LD_LIBRARY_PATH = "${pkgs.lib.makeLibraryPath libs}:/run/opengl-driver/lib";
      };
    };
}

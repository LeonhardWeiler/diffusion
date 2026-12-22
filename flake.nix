{
  description = "Dev shell for building Diffusion";

  inputs.nixpkgs.url = "github:NixOS/nixpkgs/nixos-unstable";

  outputs = { nixpkgs, ... }:
    let
      pkgs = import nixpkgs {
        system = "x86_64-linux";
        # build tools list 32 bit libs for autoPatchelf but ship no 32 bit binary; the
        # real ncurses5 is in no binary cache and would be compiled with a 32 bit gcc
        overlays = [
          (_: prev: prev.lib.optionalAttrs prev.stdenv.hostPlatform.is32bit { ncurses5 = prev.ncurses; })
        ];
        config = { allowUnfree = true; android_sdk.accept_license = true; };
      };
      # matches compileSdk and buildToolsVersion in the build files
      sdk = (pkgs.androidenv.composeAndroidPackages {
        platformVersions = [ "37" ];
        buildToolsVersions = [ "37.0.0" ];
      }).androidsdk;
    in
    {
      devShells.x86_64-linux.default = pkgs.mkShell {
        packages = [ sdk pkgs.jdk21 pkgs.just ];
        ANDROID_HOME = "${sdk}/libexec/android-sdk";
        shellHook = "unset ANDROID_SDK_ROOT";
        GRADLE_OPTS = "-Dorg.gradle.project.android.aapt2FromMavenOverride=${sdk}/libexec/android-sdk/build-tools/37.0.0/aapt2";
      };
    };
}

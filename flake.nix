# SPDX-License-Identifier: AGPL-3.0-or-later
{
  description = "Hoshi Reader for Android: build environment";

  inputs = {
    nixpkgs.url = "github:nixos/nixpkgs/nixos-unstable";

    # The dev shells, formatter and pinned toolchains of every AnkiQuest
    # repository.
    ankiquest-dev = {
      url = "github:AnkiQuest/Infra";
      inputs.nixpkgs.follows = "nixpkgs";
    };
  };

  outputs = {
    self,
    nixpkgs,
    ankiquest-dev,
  }: let
    forAllSystems = nixpkgs.lib.genAttrs ankiquest-dev.lib.systems;
  in {
    inherit (ankiquest-dev) formatter;

    # AnkiQuest/Infra's android-backend shell: JBR 21, the Android SDK with
    # NDK r29 (the app's ndkVersion), Rust for the Android targets and
    # cargo-ndk, which the app's Rust library needs.
    # Initialise the submodules first: git submodule update --init --recursive third_party/hoshidicts-kotlin-bridge
    devShells = forAllSystems (system: {
      default = ankiquest-dev.devShells.${system}.android-backend;
    });

    checks = forAllSystems (system: {
      format = ankiquest-dev.lib.formatCheck nixpkgs.legacyPackages.${system} self;
    });
  };
}

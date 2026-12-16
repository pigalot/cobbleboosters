/*
 * CobbleBoosters item cards: a Showdown rule that acts like an extra, invisible held item for chosen Pokémon.
 *
 * Loaded by ItemCardBattles.kt into Cobblemon's Showdown (GraalJS) once Showdown has started. The Kotlin side
 * puts card effects into globalThis.cobbleBoostersCards (key: Showdown pokemon uuid) when a battle starts and
 * removes them when it ends, and adds the "CobbleBoosters" rule to the battle's format. Pokémon without an entry
 * are untouched. The rule never emits item messages (Cobblemon would try to move real held items).
 *
 * Entry fields (all optional): atk, def, spa, spd, spe, accuracy, evasion, power, damage_reduction (fractions,
 * e.g. 0.1 = +10%), crit (crit stages), regen (fraction of max HP healed each turn), quick (chance to move first
 * in its priority bracket), sash (1 = survive one hit from full HP), balloon (1 = immune to Ground until hit).
 */
(function () {
	const g = globalThis;
	if (!g.cobbleBoostersCards) g.cobbleBoostersCards = new Map();
	const cards = g.cobbleBoostersCards;
	const card = (pokemon) => (pokemon && pokemon.uuid ? cards.get(pokemon.uuid) : undefined);
	const statMod = (key) => function (value, pokemon) {
		const c = card(pokemon);
		if (c && c[key]) return this.chainModify(1 + c[key]);
	};

	const rule = {
		effectType: 'Rule',
		name: 'CobbleBoosters',
		desc: 'CobbleBoosters item card effects.',

		onModifyAtk: statMod('atk'),
		onModifyDef: statMod('def'),
		onModifySpA: statMod('spa'),
		onModifySpD: statMod('spd'),
		onModifySpe: statMod('spe'),

		onModifyCritRatio(critRatio, source) {
			const c = card(source);
			if (c && c.crit) return critRatio + Math.round(c.crit);
		},

		// target = defender, source = attacker
		onModifyAccuracy(accuracy, target, source) {
			if (typeof accuracy !== 'number') return;
			let m = 1;
			const a = card(source);
			if (a && a.accuracy) m *= 1 + a.accuracy;
			const d = card(target);
			if (d && d.evasion) m /= 1 + d.evasion;
			if (m !== 1) return this.chainModify(m);
		},

		// ModifyDamage runs with target = attacker, source = defender
		onModifyDamage(damage, attacker, defender) {
			let m = 1;
			const a = card(attacker);
			if (a && a.power) m *= 1 + a.power;
			const d = card(defender);
			if (d && d.damage_reduction) m *= Math.max(0, 1 - d.damage_reduction);
			if (m !== 1) return this.chainModify(m);
		},

		onFractionalPriority(priority, pokemon) {
			const c = card(pokemon);
			if (c && c.quick && this.randomChance(Math.round(c.quick * 100), 100)) return 0.1;
		},

		onDamage(damage, target, source, effect) {
			const c = card(target);
			if (!c || !c.sash || c._sashUsed) return;
			if (effect && effect.effectType === 'Move' && target.hp === target.maxhp && damage >= target.hp) {
				c._sashUsed = true;
				this.add('-activate', target, 'CobbleBoosters');
				return target.hp - 1;
			}
		},

		onImmunity(type, pokemon) {
			const c = card(pokemon);
			if (type === 'Ground' && c && c.balloon && !c._popped) return false;
		},

		onDamagingHit(damage, target) {
			const c = card(target);
			if (c && c.balloon) c._popped = true;
		},

		onResidual() {
			for (const side of this.sides) {
				for (const pokemon of side.active) {
					const c = card(pokemon);
					if (!c || !c.regen || !pokemon || pokemon.fainted || pokemon.hp >= pokemon.maxhp) continue;
					this.heal(Math.max(1, Math.floor(pokemon.baseMaxhp * c.regen)), pokemon, pokemon);
				}
			}
		},
	};

	Dex.data.Rulesets.cobbleboosters = rule;
	try {
		const mod = Dex.mod('cobblemon');
		if (mod && mod.data && mod.data.Rulesets) mod.data.Rulesets.cobbleboosters = rule;
	} catch (e) {
		// the cobblemon mod data isn't loaded yet; it will inherit from Dex.data
	}
	return true;
})();
